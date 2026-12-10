import { useEffect, useState } from 'react';
import { content } from '../../lib/content';
import { LIST_PATH, type OfflineList } from '../../lib/offline/manager';
import { offline, useOffline } from '../../lib/offline';
import { Button, Card } from '../../ui';
import s from './settings.module.css';

const mb = (n: number) => `${(n / 1e6).toFixed(n >= 1e8 ? 0 : 1)} MB`;

/** Download the whole Bible (text, cross references, lexicon, audio timings, search index) for offline use. */
export function OfflineSection() {
  const st = useOffline();
  const [size, setSize] = useState(0);
  const [removing, setRemoving] = useState(false);

  useEffect(() => {
    void offline.init();
    content
      .json<OfflineList>(LIST_PATH, true)
      .then((l) => l && setSize(l.bytes + l.searchDbBytes))
      .catch(() => undefined);
  }, []);

  const busy = st.phase === 'downloading';
  // By files, not bytes: the first files are tiny and search.db (a third of the bytes) comes last, so bytes sit at 0% then jump.
  const pct = st.totalFiles ? Math.min(100, Math.floor((st.doneFiles / st.totalFiles) * 100)) : 0;
  const approx = size ? `about ${mb(size)}` : 'about 40 MB';

  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-offline">
      <h2 className={s.h} id="h-offline">
        Offline Bible
      </h2>
      <p className={s.hint}>
        Save the whole Bible on this device (text, cross references, Strong’s lexicon, audio timings and the search index; {approx}) so you can
        read, study and search without a connection. Audio recordings still need a connection.
      </p>

      {st.phase === 'done' && (
        <p className={s.hint} role="status" data-testid="offline-state">
          <strong>Available offline.</strong> Version {st.version}
          {st.completedAt ? `, saved ${new Date(st.completedAt).toLocaleDateString()}` : ''}.
        </p>
      )}
      {st.phase === 'stale' && (
        <p className={s.hint} role="status" data-testid="offline-state">
          A newer Bible version is available. It downloads automatically when you are online.
        </p>
      )}
      {busy && (
        <div className={s.group} data-testid="offline-state">
          <div
            className={s.meter}
            role="progressbar"
            aria-label="Offline download progress"
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={pct}
            aria-valuetext={`${pct}%`}
          >
            <div className={s.meterFill} style={{ width: `${pct}%` }} />
          </div>
          <p className={s.hint} role="status">
            {st.updating ? 'Updating' : 'Downloading'}: {Math.min(st.doneFiles, st.totalFiles).toLocaleString()} of {st.totalFiles.toLocaleString()} files · {pct}%
            {st.search === 'working' ? ' · preparing search' : ''}
          </p>
        </div>
      )}
      {st.phase === 'error' && (
        <p className={s.danger} role="alert">
          Download stopped: {st.error} Your progress is kept, so you can try again.
        </p>
      )}
      {st.quota > 0 && !busy && (
        <p className={s.hint}>
          Storage used by Word: {mb(st.usage)} of {mb(st.quota)}
          {st.persisted ? ' (kept by the browser)' : ''}.
        </p>
      )}

      <div className={s.actions}>
        {busy ? (
          <Button variant="tonal" icon="close" onClick={() => offline.cancel()}>
            Cancel
          </Button>
        ) : (
          <>
            {st.phase !== 'done' && (
              <Button icon="download" onClick={() => void offline.start()}>
                {st.phase === 'error' ? 'Try again' : st.phase === 'stale' ? 'Update now' : 'Download the Bible'}
              </Button>
            )}
            {(st.phase === 'done' || st.phase === 'stale') && (
              <Button
                variant="ghost"
                icon="trash"
                loading={removing}
                onClick={() => {
                  setRemoving(true);
                  void offline.remove().finally(() => setRemoving(false));
                }}
              >
                Remove offline copy
              </Button>
            )}
          </>
        )}
      </div>
    </Card>
  );
}
