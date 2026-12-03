import { useEffect, useState } from 'react';

interface Props {
  fromCache: boolean;
  hasPendingWrites: boolean;
}

function useOnline() {
  const [online, setOnline] = useState(() => navigator.onLine);
  useEffect(() => {
    const on = () => setOnline(true);
    const off = () => setOnline(false);
    window.addEventListener('online', on);
    window.addEventListener('offline', off);
    return () => {
      window.removeEventListener('online', on);
      window.removeEventListener('offline', off);
    };
  }, []);
  return online;
}

export function SyncBadge({ fromCache, hasPendingWrites }: Props) {
  const online = useOnline();
  let state: 'offline' | 'pending' | 'synced';
  let label: string;
  if (!online || (fromCache && hasPendingWrites)) {
    state = 'offline';
    label = hasPendingWrites ? 'Offline · changes pending sync' : 'Offline';
  } else if (hasPendingWrites) {
    state = 'pending';
    label = 'Syncing…';
  } else {
    state = 'synced';
    label = 'Synced';
  }
  return (
    <span className={`sync sync--${state}`} data-testid="sync-status" data-state={state} role="status">
      <span className="sync__dot" aria-hidden="true" />
      {label}
    </span>
  );
}
