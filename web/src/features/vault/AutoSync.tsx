import { useEffect } from 'react';
import { vault, vaultSupported } from './controller';

/** Mounted by the shell while signed in: reconciles the notes folder (if one is connected) on open, on focus and every few minutes. */
export default function VaultAutoSync({ uid }: { uid: string }) {
  useEffect(() => {
    if (!vaultSupported()) return;
    void vault.start(uid);
    return () => vault.stop();
  }, [uid]);
  return null;
}
