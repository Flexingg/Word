import { useRef, useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { useSettings } from '../../data';
import { BackupError, MAX_BACKUP_BYTES, exportBackupFile, inspectBackupText, runRestore, type Inspected, type RestoreMode, type RestoreOutcome, type RestoreProgress } from '../../lib/backup';
import { toast } from '../../lib/stores';
import { Button, Card } from '../../ui';
import b from './backup.module.css';
import s from './settings.module.css';

type Stage =
  | { name: 'idle' }
  | { name: 'preview'; inspected: Inspected; fileName: string; confirmReplace: boolean }
  | { name: 'running'; mode: RestoreMode; progress: RestoreProgress }
  | { name: 'done'; outcome: RestoreOutcome };

const fmtDate = (iso: string) => {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString();
};

/**
 * Settings > Backup and restore: writes and reads the `word-backup` JSON file Android uses (Settings > Notes & export > Back up /
 * Restore), plus the legacy WordWideWeb backup. Restore shows what the file holds, asks merge or replace, then writes through the
 * synced data layer in paced batches.
 */
export function BackupSection() {
  const { user } = useAuth();
  const { settings } = useSettings();
  const [busy, setBusy] = useState(false);
  const [stage, setStage] = useState<Stage>({ name: 'idle' });
  const [error, setError] = useState<string | null>(null);
  const input = useRef<HTMLInputElement>(null);
  if (!user) return null;
  const uid = user.uid;

  async function doExport() {
    setBusy(true);
    setError(null);
    try {
      const { filename, total } = await exportBackupFile(uid, settings);
      toast(`Saved ${filename} (${total.toLocaleString()} items)`, { kind: 'success' });
    } catch (e) {
      toast(`Backup failed: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  }

  async function onFile(file: File | undefined) {
    if (input.current) input.current.value = '';
    if (!file) return;
    setError(null);
    try {
      if (file.size > MAX_BACKUP_BYTES) throw new BackupError(`This file is too large to be a Word backup (${Math.round(file.size / 1e6)} MB; the limit is ${MAX_BACKUP_BYTES / 1024 / 1024} MB)`);
      const inspected = inspectBackupText(await file.text());
      setStage({ name: 'preview', inspected, fileName: file.name, confirmReplace: false });
    } catch (e) {
      setStage({ name: 'idle' });
      setError(e instanceof BackupError ? e.message : `Could not read this file: ${e instanceof Error ? e.message : String(e)}`);
    }
  }

  async function doRestore(inspected: Inspected, mode: RestoreMode) {
    setStage({ name: 'running', mode, progress: { phase: 'reading', done: 0, total: 0 } });
    try {
      const outcome = await runRestore(uid, inspected, mode, (progress) => setStage({ name: 'running', mode, progress }));
      setStage({ name: 'done', outcome });
      toast(outcome.failed || outcome.incomplete ? 'Restore finished with problems' : 'Restore finished', { kind: outcome.failed || outcome.incomplete ? 'error' : 'success' });
    } catch (e) {
      setStage({ name: 'idle' });
      setError(`Restore failed: ${e instanceof Error ? e.message : String(e)}`);
    }
  }

  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-backup">
      <h2 className={s.h} id="h-backup">
        Backup and restore
      </h2>
      <p className={s.hint}>
        Back up saves a <code>word-backup</code> file that the Android app can restore, and restore reads a backup from Android, from this app or from the old WordWideWeb app.
      </p>
      <div className={s.actions}>
        <Button variant="tonal" icon="share" loading={busy} disabled={stage.name === 'running'} onClick={() => void doExport()}>
          Back up (.json)
        </Button>
        <Button variant="tonal" disabled={busy || stage.name === 'running'} onClick={() => input.current?.click()}>
          Restore…
        </Button>
        <input
          ref={input}
          type="file"
          accept=".json,application/json,text/*"
          className="sr-only"
          data-testid="restore-file"
          aria-label="Choose a backup file"
          tabIndex={-1}
          onChange={(e) => void onFile(e.target.files?.[0])}
        />
      </div>
      {error && (
        <p className={s.danger} role="alert" data-testid="backup-error">
          {error}
        </p>
      )}

      {stage.name === 'preview' && <Preview stage={stage} setStage={setStage} onRestore={(mode) => void doRestore(stage.inspected, mode)} />}

      {stage.name === 'running' && <Running mode={stage.mode} progress={stage.progress} />}

      {stage.name === 'done' && <Summary outcome={stage.outcome} onClose={() => setStage({ name: 'idle' })} />}
    </Card>
  );
}

function Preview({ stage, setStage, onRestore }: { stage: Extract<Stage, { name: 'preview' }>; setStage: (s: Stage) => void; onRestore: (m: RestoreMode) => void }) {
  const { inspected } = stage;
  const legacy = inspected.kind === 'legacy';
  return (
    <div className={b.panel} role="group" aria-label="Restore preview" data-testid="restore-preview">
      <h3 className={s.h3}>{legacy ? 'Import WordWideWeb backup' : 'Restore backup'}</h3>
      <p className={s.hint}>
        {stage.fileName}
        {inspected.createdAt ? ` · created ${fmtDate(inspected.createdAt)}` : ''}
        {inspected.kind === 'word' && inspected.appVersion ? ` · by ${inspected.appVersion}` : ''}
      </p>
      {inspected.rows.length || (inspected.kind === 'word' && inspected.hasSettings) ? (
        <ul className={b.counts} aria-label="What is in this backup">
          {inspected.rows.map((r) => (
            <li key={r.label}>
              <span>{r.label}</span>
              <b>{r.count.toLocaleString()}</b>
            </li>
          ))}
          {inspected.kind === 'word' && inspected.hasSettings && (
            <li>
              <span>Settings</span>
              <b>yes</b>
            </li>
          )}
        </ul>
      ) : (
        <p className={s.hint}>This backup is empty.</p>
      )}
      {inspected.notes.map((n) => (
        <p key={n} className={s.hint}>
          {n}
        </p>
      ))}
      {!legacy && (
        <p className={s.hint}>
          <b>Merge</b> keeps what you have and adds or updates items from the backup (newer note edits win). <b>Replace everything</b> removes everything in Word that is not in the backup first.
        </p>
      )}
      <div className={s.actions}>
        {legacy ? (
          <Button onClick={() => onRestore('merge')}>Import</Button>
        ) : stage.confirmReplace ? (
          <>
            <Button variant="danger" onClick={() => onRestore('replace')}>
              Yes, replace everything
            </Button>
            <Button variant="ghost" onClick={() => setStage({ ...stage, confirmReplace: false })}>
              Back
            </Button>
          </>
        ) : (
          <>
            <Button onClick={() => onRestore('merge')}>Merge</Button>
            <Button variant="tonal" onClick={() => setStage({ ...stage, confirmReplace: true })}>
              Replace everything
            </Button>
          </>
        )}
        {!stage.confirmReplace && (
          <Button variant="ghost" onClick={() => setStage({ name: 'idle' })}>
            Cancel
          </Button>
        )}
      </div>
    </div>
  );
}

function Running({ mode, progress }: { mode: RestoreMode; progress: RestoreProgress }) {
  const pct = progress.total ? Math.min(100, Math.floor((progress.done / progress.total) * 100)) : 0;
  const text =
    progress.phase === 'reading' ? 'Reading your data…' : progress.phase === 'settings' ? 'Applying settings…' : `Writing ${progress.done.toLocaleString()} of ${progress.total.toLocaleString()} changes`;
  return (
    <div className={b.panel} data-testid="restore-progress">
      <div className={s.meter} role="progressbar" aria-label="Restore progress" aria-valuemin={0} aria-valuemax={100} aria-valuenow={pct} aria-valuetext={`${pct}%`}>
        <div className={s.meterFill} style={{ width: `${pct}%` }} />
      </div>
      <p className={s.hint} role="status">
        {mode === 'replace' ? 'Replacing' : 'Restoring'}: {text}
      </p>
    </div>
  );
}

function Summary({ outcome, onClose }: { outcome: RestoreOutcome; onClose: () => void }) {
  const changed = outcome.counts.reduce((n, c) => n + c.written + c.removed, 0);
  return (
    <div className={b.panel} role="status" data-testid="restore-summary">
      <h3 className={s.h3}>{outcome.failed || outcome.incomplete ? 'Restore finished with problems' : 'Restore finished'}</h3>
      <p>{outcome.summary}.</p>
      <p className={s.hint}>
        {outcome.total === 0 ? 'Everything in the backup was already here: nothing changed.' : `${changed.toLocaleString()} change${changed === 1 ? '' : 's'} written (${outcome.written.toLocaleString()} of ${outcome.total.toLocaleString()} sent).`}
        {outcome.settingsApplied ? ' Settings applied.' : ''}
      </p>
      {outcome.counts.length > 0 && (
        <ul className={b.counts} aria-label="Restore details" data-testid="restore-details">
          {outcome.counts.map((c) => (
            <li key={c.label}>
              <span>{c.label}</span>
              <span>
                {c.written ? `${c.written.toLocaleString()} written` : ''}
                {c.written && (c.skipped || c.removed) ? ', ' : ''}
                {c.removed ? `${c.removed.toLocaleString()} removed` : ''}
                {c.removed && c.skipped ? ', ' : ''}
                {c.skipped ? `${c.skipped.toLocaleString()} unchanged` : ''}
              </span>
            </li>
          ))}
        </ul>
      )}
      {outcome.incomplete && (
        <p className={s.danger} role="alert">
          The connection looks slow or offline, so the restore stopped part way. What was sent will sync when you are back online; restore the same file again to finish.
        </p>
      )}
      {outcome.failed > 0 && (
        <p className={s.danger} role="alert">
          {outcome.failed.toLocaleString()} change{outcome.failed === 1 ? '' : 's'} were refused: {outcome.errors.slice(0, 3).join('; ')}
        </p>
      )}
      {outcome.warnings.map((w) => (
        <p key={w} className={s.hint}>
          {w}
        </p>
      ))}
      <div className={s.actions}>
        <Button variant="tonal" onClick={onClose}>
          Done
        </Button>
      </div>
    </div>
  );
}
