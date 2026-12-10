import { useEffect, useRef, useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { useCollection, useNotes } from '../../data';
import { toast, useStore } from '../../lib/stores';
import { filesFromFolder, filesFromZip, importFiles, type ImportResult } from '../../lib/vault/importFiles';
import { Button, Card } from '../../ui';
import { buildExportZip, downloadBlob } from '../notes/exportVault';
import { vault, vaultStore } from './controller';
import { FirestoreSource } from './firestoreSource';
import s from './vault.module.css';

const isoDay = () => new Date().toISOString().slice(0, 10);

function describeImport(r: ImportResult): string {
  const parts = [`${r.created} new`, `${r.updated} updated`, `${r.unchanged} unchanged`];
  if (r.older > 0) parts.push(`${r.older} older than the app`);
  if (r.errors.length > 0) parts.push(`${r.errors.length} problem(s)`);
  return parts.join(', ');
}

/**
 * Settings > Notes folder. Chromium desktop: a folder kept in step with your notes in both directions (Android's two-way
 * Markdown vault). Other browsers: zip export and one-way zip / folder import, because a web page cannot keep access to a
 * folder there.
 */
export function VaultSection() {
  const { user } = useAuth();
  const uid = user?.uid;
  const st = useStore(vaultStore);
  const { notes } = useNotes();
  const highlights = useCollection('highlights');
  const bookmarks = useCollection('bookmarks');
  const zipInput = useRef<HTMLInputElement>(null);
  const folderInput = useRef<HTMLInputElement>(null);
  const [busy, setBusy] = useState<'' | 'export' | 'import'>('');
  const [importMsg, setImportMsg] = useState('');
  const [importErrors, setImportErrors] = useState<string[]>([]);

  // Idempotent: the app shell starts it too, so reconciliation also runs while another screen is open.
  useEffect(() => {
    if (uid && st.supported) void vault.start(uid);
  }, [uid, st.supported]);

  async function exportZip() {
    setBusy('export');
    try {
      const { zip, files } = await buildExportZip(notes, highlights.docs, bookmarks.docs);
      downloadBlob(zip, `word-export-${isoDay()}.zip`);
      toast(`Exported ${files} files`, { kind: 'success' });
    } catch (e) {
      toast(`Export failed: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy('');
    }
  }

  async function runImport(read: () => Promise<import('../../lib/vault/importFiles').ImportFile[]>) {
    if (!uid) return;
    setBusy('import');
    setImportMsg('');
    setImportErrors([]);
    const source = new FirestoreSource(uid);
    try {
      const files = await read();
      if (files.length === 0) {
        setImportMsg('No Markdown notes found there.');
        return;
      }
      await source.ready();
      const r = await importFiles(files, source);
      setImportMsg(`Imported ${files.length} file(s): ${describeImport(r)}.`);
      setImportErrors(r.errors.slice(0, 5));
      toast(`Imported: ${describeImport(r)}`, { kind: r.errors.length ? 'error' : 'success' });
    } catch (e) {
      const m = e instanceof Error ? e.message : String(e);
      setImportMsg(`Import failed: ${m}`);
      toast(`Import failed: ${m}`, { kind: 'error' });
    } finally {
      source.close();
      setBusy('');
    }
  }

  const c = st.config;
  const when = c.lastSyncMs ? new Date(c.lastSyncMs).toLocaleString() : 'Not synced yet';

  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-vault">
      <h2 className={s.h} id="h-vault">
        Notes folder
      </h2>

      {!st.supported ? (
        <p className={s.hint} data-testid="vault-unsupported">
          Live folder sync needs a browser that lets a web page keep read and write access to a folder (the File System Access API): Chrome, Edge and other Chromium
          browsers on a desktop. Safari and Firefox do not offer it, so here you can export everything as a zip and import a zip or a folder of Markdown files (one-way:
          Word never changes your files). For live two-way sync use Word on Android or a Chromium browser.
        </p>
      ) : (
        <p className={s.hint}>
          Keep a folder of Markdown files (an Obsidian, Logseq, Syncthing or Git vault works well) in step with your notes. Edit, add, move or delete files under{' '}
          <code>Word/Notes</code> and Word reads them back; if a note changed on both sides, Word keeps its version and saves yours as{' '}
          <code>name (conflict date time).md</code> next to it.
        </p>
      )}

      {st.supported && st.configured && (
        <>
          <dl className={s.facts}>
            <dt>Folder</dt>
            <dd data-testid="vault-folder">{c.folderName || 'Chosen folder'}</dd>
            <dt>Last sync</dt>
            <dd data-testid="vault-last-sync">{st.syncing ? 'Syncing…' : when}</dd>
            {c.lastStatus && (
              <>
                <dt>Status</dt>
                <dd data-testid="vault-status">{c.lastStatus}</dd>
              </>
            )}
          </dl>
          {c.lastSyncMs > 0 && (
            <ul className={s.counts} data-testid="vault-counts" aria-label="Last sync">
              <li>Imported {c.lastImported}</li>
              <li>Exported {c.lastExported}</li>
              <li>Conflicts {c.lastConflicts}</li>
              <li>Errors {c.lastErrors}</li>
            </ul>
          )}
          {st.permission !== 'granted' && (
            <div className={s.notice} role="status" data-testid="vault-permission">
              Your browser asks again for access to this folder after the page was reloaded.
              {st.permission === 'denied' ? ' Access was denied: allow it in the browser’s site settings, or choose the folder again.' : ''}
            </div>
          )}
          {st.error && (
            <p className={s.danger} role="alert" data-testid="vault-error">
              {st.error}
            </p>
          )}
          {c.errors.length > 0 && (
            <ul className={s.errors} data-testid="vault-errors">
              {c.errors.map((e) => (
                <li key={e}>{e}</li>
              ))}
            </ul>
          )}
          <label className={s.toggle}>
            <span className={s.toggleText}>
              <span>Two-way sync</span>
              <span className={s.hint}>Notes edited, added, moved or deleted in the folder come back into Word. Off: Word only writes files.</span>
            </span>
            <input type="checkbox" role="switch" aria-label="Two-way sync" checked={c.twoWay} onChange={(e) => void vault.setTwoWay(e.target.checked)} />
          </label>
        </>
      )}

      {st.supported && !st.configured && st.error && (
        <p className={s.danger} role="alert" data-testid="vault-error">
          {st.error}
        </p>
      )}

      <div className={s.actions}>
        {st.supported && !st.configured && (
          <Button icon="plus" onClick={() => void vault.chooseFolder()}>
            Choose sync folder
          </Button>
        )}
        {st.supported && st.configured && st.permission !== 'granted' && (
          <Button icon="refresh" onClick={() => void vault.reconnect()}>
            Reconnect folder
          </Button>
        )}
        {st.supported && st.configured && st.permission === 'granted' && (
          <Button icon="refresh" loading={st.syncing} onClick={() => void vault.syncNow()}>
            Sync now
          </Button>
        )}
        {st.supported && st.configured && (
          <Button variant="tonal" onClick={() => void vault.chooseFolder()}>
            Change folder
          </Button>
        )}
        {st.supported && st.configured && (
          <Button variant="ghost" icon="close" onClick={() => void vault.disconnect()}>
            Disconnect
          </Button>
        )}
      </div>

      <h3 className={s.hint}>Zip and folder files</h3>
      <div className={s.actions}>
        <Button variant="tonal" icon="download" loading={busy === 'export'} onClick={() => void exportZip()}>
          Export zip
        </Button>
        <Button variant="tonal" icon="plus" loading={busy === 'import'} onClick={() => zipInput.current?.click()}>
          Import zip
        </Button>
        {!st.supported && (
          <Button variant="tonal" icon="plus" loading={busy === 'import'} onClick={() => folderInput.current?.click()}>
            Import folder
          </Button>
        )}
      </div>
      <input
        ref={zipInput}
        className={s.file}
        type="file"
        accept=".zip,application/zip"
        aria-label="Zip file to import"
        data-testid="vault-zip-input"
        onChange={(e) => {
          const f = e.target.files?.[0];
          e.target.value = '';
          if (f) void runImport(async () => filesFromZip(new Uint8Array(await f.arrayBuffer())));
        }}
      />
      <input
        ref={folderInput}
        className={s.file}
        type="file"
        multiple
        aria-label="Folder to import"
        data-testid="vault-folder-input"
        {...({ webkitdirectory: '' } as Record<string, string>)}
        onChange={(e) => {
          const list = Array.from(e.target.files ?? []);
          e.target.value = '';
          if (list.length) void runImport(() => filesFromFolder(list));
        }}
      />
      {importMsg && (
        <p className={s.hint} role="status" data-testid="vault-import-result">
          {importMsg}
        </p>
      )}
      {importErrors.length > 0 && (
        <ul className={s.errors}>
          {importErrors.map((e) => (
            <li key={e}>{e}</li>
          ))}
        </ul>
      )}
      <p className={s.hint}>
        Imports merge into your notes: a note that is already here is only changed by a newer file, nothing is deleted, and nothing is written back to the zip or folder.
      </p>
    </Card>
  );
}

export default VaultSection;
