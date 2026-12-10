/**
 * Firebase-bound part of backup & restore: loading the user's documents, executing a restore plan through the data layer
 * (`put` / `remove` / `updateSettings`, so every write syncs to Firestore like any other edit) and downloading an export.
 */
import { getDocs } from 'firebase/firestore';
import { COLLECTION_NAMES, collectionRef, converterFor, put, remove, updateSettings, type CollectionName, type Doc, type WordSettings } from '../../data';
import type { CollectionMap } from '../../data/schema';
import { buildBackup, backupFilename, emptyDocs, type CollectionDocs } from './build';
import { encodeBackup } from './codec';
import type { Inspected } from './inspect';
import { planLegacyImport } from './legacy';
import { planRestore, summarize, type RestorePlan, type WriteOp } from './plan';
import type { RestoreMode } from './types';

export const APP_VERSION = 'word-web 0.1.0';

/** Every document of every collection of `uid`, tombstones included (server first, local cache when offline). */
export async function loadAllDocs(uid: string): Promise<CollectionDocs> {
  const out = emptyDocs() as unknown as Record<CollectionName, Doc<CollectionName>[]>;
  await Promise.all(
    COLLECTION_NAMES.map(async (name) => {
      const snap = await getDocs(collectionRef(uid, name).withConverter(converterFor(name)));
      out[name] = snap.docs.map((d) => d.data()).filter((d): d is NonNullable<typeof d> => d !== null);
    }),
  );
  return out as unknown as CollectionDocs;
}

export interface ExportResult {
  filename: string;
  counts: Record<string, number>;
  total: number;
}

/** Builds a `word-backup` file from the user's data and downloads it. */
export async function exportBackupFile(uid: string, settings: WordSettings, now = new Date()): Promise<ExportResult> {
  const docs = await loadAllDocs(uid);
  const file = buildBackup(docs, settings, now, APP_VERSION);
  const text = encodeBackup(file);
  const filename = backupFilename(now);
  download(filename, text);
  const counts: Record<string, number> = {};
  for (const [k, v] of Object.entries(file.data)) if (Array.isArray(v) && v.length) counts[k] = v.length;
  return { filename, counts, total: Object.values(counts).reduce((a, b) => a + b, 0) };
}

function download(filename: string, text: string) {
  const url = URL.createObjectURL(new Blob([text], { type: 'application/json' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

// ---- restore -----------------------------------------------------------------------------------------------------------------

export interface RestoreProgress {
  phase: 'reading' | 'writing' | 'settings' | 'done';
  done: number;
  total: number;
}

export interface RestoreOutcome {
  summary: string;
  /** Writes sent and acknowledged (or queued by the offline cache). */
  written: number;
  total: number;
  failed: number;
  /** The server did not acknowledge a batch in time (offline?): the remaining writes were not started. */
  incomplete: boolean;
  settingsApplied: boolean;
  warnings: string[];
  errors: string[];
  counts: RestorePlan['counts'];
}

export interface ExecOptions {
  /** Writes in flight at once. */
  chunk?: number;
  /** How long to wait for the server to acknowledge a batch before treating the connection as down. */
  ackTimeoutMs?: number;
}

const sleep = (ms: number) => new Promise<'timeout'>((r) => setTimeout(() => r('timeout'), ms));

/** Sends the plan's writes in paced batches and applies the settings patch. */
export async function executePlan(
  uid: string,
  plan: RestorePlan,
  onProgress: (p: RestoreProgress) => void = () => undefined,
  opts: ExecOptions = {},
): Promise<{ written: number; failed: number; incomplete: boolean; settingsApplied: boolean; errors: string[] }> {
  const chunk = opts.chunk ?? 50;
  const ackTimeoutMs = opts.ackTimeoutMs ?? 20_000;
  const total = plan.ops.length;
  let written = 0;
  let failed = 0;
  let incomplete = false;
  const errors: string[] = [];
  onProgress({ phase: 'writing', done: 0, total });

  for (let i = 0; i < total; i += chunk) {
    const batch = plan.ops.slice(i, i + chunk);
    let acked = 0;
    const pending = batch.map((op) =>
      send(uid, op).then(
        () => void acked++,
        (e: unknown) => {
          failed++;
          if (errors.length < 5) errors.push(`${op.name}/${op.id}: ${e instanceof Error ? e.message : String(e)}`);
        },
      ),
    );
    const r = await Promise.race([Promise.all(pending), sleep(ackTimeoutMs)]);
    written += acked;
    onProgress({ phase: 'writing', done: Math.min(total, i + batch.length), total });
    if (r === 'timeout') {
      // The batch is queued in the offline cache and will sync when the connection is back, but do not pile up more behind it.
      incomplete = i + batch.length < total;
      written += batch.length - acked - failed;
      break;
    }
  }

  let settingsApplied = false;
  if (plan.settings && !incomplete) {
    onProgress({ phase: 'settings', done: total, total });
    try {
      await Promise.race([updateSettings(plan.settings), sleep(ackTimeoutMs)]);
      settingsApplied = true;
    } catch (e) {
      errors.push(`settings: ${e instanceof Error ? e.message : String(e)}`);
    }
  }
  onProgress({ phase: 'done', done: total, total });
  return { written, failed, incomplete, settingsApplied, errors };
}

function send(uid: string, op: WriteOp): Promise<void> {
  try {
    if (op.op === 'remove') return remove(uid, op.name, op.id);
    return put(uid, op.name, op.data as unknown as CollectionMap[typeof op.name], op.id).done;
  } catch (e) {
    return Promise.reject(e instanceof Error ? e : new Error(String(e)));
  }
}

/** Plans (from the data as it is now) and executes a restore of a chosen, already inspected file. */
export async function runRestore(
  uid: string,
  inspected: Inspected,
  mode: RestoreMode,
  onProgress: (p: RestoreProgress) => void = () => undefined,
  opts?: ExecOptions,
): Promise<RestoreOutcome> {
  onProgress({ phase: 'reading', done: 0, total: 0 });
  const docs = await loadAllDocs(uid);
  const effective: RestoreMode = inspected.kind === 'legacy' ? 'merge' : mode;
  const plan = inspected.kind === 'legacy' ? planLegacyImport(inspected.parsed, docs) : planRestore(inspected.file, docs, effective);
  const run = await executePlan(uid, plan, onProgress, opts);
  const summary =
    inspected.kind === 'legacy'
      ? `Imported ${plan.counts.map((c) => `${c.written} of ${c.incoming} ${c.label}`).join(' and ') || 'nothing'} from WordWideWeb`
      : summarize(plan.counts, effective);
  return { summary, total: plan.ops.length, ...run, warnings: plan.warnings, counts: plan.counts };
}
