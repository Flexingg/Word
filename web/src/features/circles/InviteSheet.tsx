import { useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { buildInviteLink } from '../../lib/circles/links';
import { toast } from '../../lib/stores';
import { Button, Icon, Sheet, Spinner } from '../../ui';
import { createInvite, revokeInvite, whoOf } from './api';
import { useInvites } from './hooks';
import { QrCode } from './QrCode';
import s from './circles.module.css';

function expiryText(ms: number | null): string {
  if (ms == null) return '';
  const days = Math.ceil((ms - Date.now()) / 86_400_000);
  return days <= 1 ? 'expires today' : `expires in ${days} days`;
}

export async function copyText(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    return false;
  }
}

/** Owner-only: create, copy, show as QR and revoke invite links. */
export function InviteSheet({ open, onClose, cid, circleName }: { open: boolean; onClose: () => void; cid: string; circleName: string }) {
  const { user } = useAuth();
  const invites = useInvites(cid, open);
  const [busy, setBusy] = useState(false);
  const [qr, setQr] = useState<string | null>(null);

  const create = async () => {
    if (!user) return;
    setBusy(true);
    try {
      const token = await createInvite(cid, circleName, whoOf(user));
      setQr(token);
    } catch (e) {
      toast(`Could not create the link: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  };
  const copy = async (token: string) => {
    const ok = await copyText(buildInviteLink(cid, token));
    toast(ok ? 'Link copied' : 'Copy failed. Select the link and copy it by hand.', { kind: ok ? 'success' : 'error' });
  };
  const share = async (token: string) => {
    const url = buildInviteLink(cid, token);
    if (navigator.share) await navigator.share({ title: `Join ${circleName}`, text: `Join ${circleName} on Word`, url }).catch(() => undefined);
    else await copy(token);
  };
  const revoke = async (token: string) => {
    try {
      await revokeInvite(cid, token);
      if (qr === token) setQr(null);
      toast('Link revoked', { kind: 'info' });
    } catch (e) {
      toast(`Could not revoke: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    }
  };

  return (
    <Sheet open={open} onClose={onClose} title="Invite people">
      <div className={s.form}>
        <p className={s.hint}>Anyone signed in who opens a link joins the circle. Links expire after 7 days, or you can revoke them here.</p>
        <Button icon="link" onClick={create} loading={busy}>
          Create invite link
        </Button>
        {invites.loading ? (
          <Spinner />
        ) : invites.data.length === 0 ? (
          <p className={s.muted}>No active links.</p>
        ) : (
          <ul className={s.list}>
            {invites.data.map((i) => (
              <li key={i.token} className={s.section}>
                <div className={s.linkBox}>
                  <input readOnly value={buildInviteLink(cid, i.token)} aria-label="Invite link" onFocus={(e) => e.currentTarget.select()} />
                </div>
                <div className={s.actions}>
                  <Button size="sm" variant="tonal" icon="copy" onClick={() => copy(i.token)}>
                    Copy
                  </Button>
                  <Button size="sm" variant="tonal" icon="share" onClick={() => share(i.token)}>
                    Share
                  </Button>
                  <Button size="sm" variant="tonal" onClick={() => setQr(qr === i.token ? null : i.token)}>
                    {qr === i.token ? 'Hide QR' : 'QR code'}
                  </Button>
                  <Button size="sm" variant="danger" icon="trash" onClick={() => revoke(i.token)}>
                    Revoke
                  </Button>
                  <span className={s.small}>
                    <Icon name="clock" size={14} /> {expiryText(i.expiresMs)}
                  </span>
                </div>
                {qr === i.token && <QrCode text={buildInviteLink(cid, i.token)} label={`QR code to join ${circleName}`} />}
              </li>
            ))}
          </ul>
        )}
      </div>
    </Sheet>
  );
}
