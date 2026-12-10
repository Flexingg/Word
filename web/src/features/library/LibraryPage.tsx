import { useEffect, useRef, useState } from 'react';
import {
  dismissImport,
  exportLibrary,
  importLibrary,
  refreshModules,
  removeModule,
  startImport,
  useLibrary,
} from '../../lib/modules/client';
import type { ModuleInfo, ModuleType } from '../../lib/modules/types';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, Icon, IconButton, PageHeader, Sheet, Spinner } from '../../ui';
import { TYPE_HEADING, TYPE_LABEL, formatSize, moduleSummary } from './format';
import s from './library.module.css';

/** What the file picker offers: SWORD / USFM / OSIS zips, single USFM and OSIS files, and Markdown or text books. */
const ACCEPT = '.zip,.usfm,.sfm,.xml,.osis,.md,.markdown,.txt';
const ORDER: ModuleType[] = ['BIBLE', 'COMMENTARY', 'BOOK'];

const errorText = (e: unknown) => (e instanceof Error ? e.message : String(e));

/** The module library: import Bibles, commentaries and books from files, keep them on this device, back them up. */
export function LibraryPage() {
  const { modules, loaded, importState } = useLibrary();
  const fileInput = useRef<HTMLInputElement>(null);
  const restoreInput = useRef<HTMLInputElement>(null);
  const [dragging, setDragging] = useState(false);
  const [info, setInfo] = useState<ModuleInfo | null>(null);
  const [confirm, setConfirm] = useState<ModuleInfo | null>(null);
  const [exporting, setExporting] = useState(false);
  const [restoring, setRestoring] = useState(false);
  const running = importState.phase === 'running';

  useEffect(() => {
    void refreshModules();
  }, []);

  const pick = (files: FileList | File[] | null) => {
    const list = files ? Array.from(files) : [];
    if (list.length === 0) return;
    if (!startImport(list)) toast('An import is already running.', { kind: 'info' });
    if (fileInput.current) fileInput.current.value = '';
  };

  const doExport = async () => {
    setExporting(true);
    try {
      const { blob, count } = await exportLibrary();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'word-library.zip';
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10_000);
      toast(`Exported ${count} module${count === 1 ? '' : 's'}`, { kind: 'success' });
    } catch (e) {
      toast(`Export failed: ${errorText(e)}`, { kind: 'error' });
    } finally {
      setExporting(false);
    }
  };

  const doRestore = async (file: File | undefined) => {
    if (!file) return;
    setRestoring(true);
    try {
      const list = await importLibrary(file);
      toast(`Restored ${list.length} module${list.length === 1 ? '' : 's'}`, { kind: 'success' });
    } catch (e) {
      toast(errorText(e), { kind: 'error' });
    } finally {
      setRestoring(false);
      if (restoreInput.current) restoreInput.current.value = '';
    }
  };

  const doRemove = async (m: ModuleInfo) => {
    setConfirm(null);
    try {
      await removeModule(m.id);
      toast('Module removed', { kind: 'success' });
    } catch (e) {
      toast(`Could not remove it: ${errorText(e)}`, { kind: 'error' });
    }
  };

  return (
    <div className={s.page}>
      <PageHeader
        title="Library"
        subtitle="Bibles, commentaries and books you add from files. They are stored on this device only and never uploaded."
      />

      <div
        className={`${s.dropzone} ${dragging ? s.dropzoneActive : ''}`}
        onDragOver={(e) => {
          e.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={(e) => {
          e.preventDefault();
          setDragging(false);
          pick(e.dataTransfer.files);
        }}
      >
        <Icon name="read" size={26} />
        <p className={s.muted}>
          Drop a SWORD module (.zip), USFM (.usfm, .sfm, or a .zip of them), OSIS (.xml, .osis) or a Markdown book (.md, .txt) here,
          or choose from your device.
        </p>
        <input
          ref={fileInput}
          type="file"
          accept={ACCEPT}
          multiple
          hidden
          aria-label="Module file"
          data-testid="library-file-input"
          onChange={(e) => pick(e.target.files)}
        />
        <Button icon="plus" loading={running} onClick={() => fileInput.current?.click()}>
          Import module
        </Button>
      </div>

      {importState.phase !== 'idle' && (
        <Card variant="tonal" className={s.status}>
          {importState.phase === 'running' && (
            <>
              <div className={s.statusRow} role="status">
                <p className={s.statusText}>Importing {importState.name}</p>
                <span className={s.small}>{Math.round(importState.fraction * 100)}%</span>
              </div>
              <div className={s.track}>
                <div
                  className={s.fill}
                  role="progressbar"
                  aria-label={`Importing ${importState.name}`}
                  aria-valuemin={0}
                  aria-valuemax={100}
                  aria-valuenow={Math.round(importState.fraction * 100)}
                  style={{ width: `${Math.round(importState.fraction * 100)}%` }}
                />
              </div>
            </>
          )}
          {importState.phase === 'done' && (
            <div className={s.statusRow}>
              <p className={s.statusText} role="status">
                {importState.modules.length === 1 ? `Imported ${importState.modules[0]!.name}` : `Imported ${importState.modules.length} modules`}
              </p>
              <Button size="sm" variant="ghost" onClick={dismissImport}>
                Dismiss
              </Button>
            </div>
          )}
          {importState.phase === 'failed' && (
            <div className={s.statusRow}>
              <p className={`${s.statusText} ${s.error}`} role="alert">
                {importState.message}
              </p>
              <Button size="sm" variant="ghost" onClick={dismissImport}>
                Dismiss
              </Button>
            </div>
          )}
        </Card>
      )}

      {!loaded ? (
        <div className={s.center}>
          <Spinner />
        </div>
      ) : modules.length === 0 ? (
        <EmptyState
          icon="read"
          title="No modules yet"
          description="Import a Bible translation to compare it with the reader's text, or a commentary to read beside any verse. Modules stay on this device."
        />
      ) : (
        ORDER.map((type) => {
          const list = modules.filter((m) => m.type === type);
          if (list.length === 0) return null;
          return (
            <section key={type} className={s.section} aria-label={TYPE_HEADING[type]}>
              <div className={s.sectionHead}>
                <h2 className={s.sectionTitle}>{TYPE_HEADING[type]}</h2>
                <span className={s.small}>Stored on this device</span>
              </div>
              <ul className={s.list}>
                {list.map((m) => (
                  <li key={m.id}>
                    <Card variant="surface" className={s.stack} data-testid={`module-${m.id}`}>
                      <div className={s.row}>
                        <div className={s.grow}>
                          <h3 className={s.name}>{m.name}</h3>
                          <p className={s.muted}>{moduleSummary(m)}</p>
                        </div>
                        <div className={s.rowActions}>
                          <IconButton icon="info" label={`About ${m.name}`} size="sm" onClick={() => setInfo(m)} />
                          <IconButton icon="trash" label={`Remove ${m.name}`} size="sm" onClick={() => setConfirm(m)} />
                        </div>
                      </div>
                      {m.type === 'BOOK' && (
                        <div className={s.actions}>
                          <Button size="sm" icon="read" to={`/library/book/${encodeURIComponent(m.id)}`}>
                            Read
                          </Button>
                        </div>
                      )}
                    </Card>
                  </li>
                ))}
              </ul>
            </section>
          );
        })
      )}

      <section className={s.section} aria-label="Backup">
        <div className={s.sectionHead}>
          <h2 className={s.sectionTitle}>Backup</h2>
        </div>
        <p className={s.muted}>
          Modules are kept on this device only. Export the library to a zip of the original files, and import it on another device
          or after clearing the browser's data.
        </p>
        <div className={s.actions}>
          <Button variant="tonal" icon="download" loading={exporting} disabled={modules.length === 0} onClick={() => void doExport()}>
            Export library
          </Button>
          <input
            ref={restoreInput}
            type="file"
            accept=".zip"
            hidden
            aria-label="Library backup file"
            data-testid="library-restore-input"
            onChange={(e) => void doRestore(e.target.files?.[0])}
          />
          <Button variant="tonal" icon="refresh" loading={restoring} disabled={running} onClick={() => restoreInput.current?.click()}>
            Import library
          </Button>
        </div>
      </section>

      <Sheet open={info !== null} onClose={() => setInfo(null)} title={info?.name ?? ''} size="auto">
        {info && (
          <div className={s.sheetBody}>
            <dl className={s.facts}>
              <dt>Type</dt>
              <dd>{TYPE_LABEL[info.type]}</dd>
              {info.language && (
                <>
                  <dt>Language</dt>
                  <dd>{info.language}</dd>
                </>
              )}
              <dt>Format</dt>
              <dd>{info.format}</dd>
              <dt>Size</dt>
              <dd>{formatSize(info.sizeBytes)}</dd>
              <dt>Imported</dt>
              <dd>{new Date(info.importedAt).toLocaleDateString()}</dd>
              <dt>Stored</dt>
              <dd>on this device</dd>
            </dl>
            <h3 className={s.sectionTitle}>About and license</h3>
            <p className={s.about}>{info.about || 'No license or about text came with this module.'}</p>
          </div>
        )}
      </Sheet>

      <Sheet open={confirm !== null} onClose={() => setConfirm(null)} title={`Remove ${confirm?.name ?? ''}?`} size="auto">
        {confirm && (
          <div className={s.sheetBody}>
            <p className={s.muted}>The module and its kept original are deleted from this device. You can import the file again later.</p>
            <div className={s.actions}>
              <Button variant="danger" onClick={() => void doRemove(confirm)}>
                Remove
              </Button>
              <Button variant="ghost" onClick={() => setConfirm(null)}>
                Cancel
              </Button>
            </div>
          </div>
        )}
      </Sheet>
    </div>
  );
}
