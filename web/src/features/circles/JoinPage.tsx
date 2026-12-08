import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { isValidCircleId, isValidToken } from '../../lib/circles/links';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, Spinner } from '../../ui';
import { getInvitePreview, isMember, joinCircle, whoOf, type InvitePreview } from './api';
import s from './circles.module.css';

type State = { kind: 'loading' } | { kind: 'invalid' } | { kind: 'error'; message: string } | { kind: 'member' } | { kind: 'preview'; preview: InvitePreview };

/**
 * /j/:cid/:token. Signed-out visitors never reach this component: the app's auth gate shows the sign-in screen first and,
 * since the URL is kept, renders this page once they are in. Shows the invite preview, then runs the join batch.
 */
export default function JoinPage() {
  const { cid = '', token = '' } = useParams();
  const { user } = useAuth();
  const navigate = useNavigate();
  const [state, setState] = useState<State>({ kind: 'loading' });
  const [busy, setBusy] = useState(false);
  const wellFormed = isValidCircleId(cid) && isValidToken(token);

  const load = useCallback(async () => {
    if (!user || !wellFormed) return setState({ kind: 'invalid' });
    setState({ kind: 'loading' });
    try {
      if (await isMember(cid, user.uid)) return setState({ kind: 'member' });
      const preview = await getInvitePreview(cid, token);
      setState(preview ? { kind: 'preview', preview } : { kind: 'invalid' });
    } catch (e) {
      setState({ kind: 'error', message: e instanceof Error ? e.message : String(e) });
    }
  }, [cid, token, user, wellFormed]);

  useEffect(() => {
    void load();
  }, [load]);

  const join = async () => {
    if (!user || state.kind !== 'preview') return;
    setBusy(true);
    try {
      await joinCircle(cid, token, whoOf(user), state.preview.circleName);
      toast(`Joined ${state.preview.circleName}`, { kind: 'success' });
      navigate(`/circles/${cid}`, { replace: true });
    } catch (e) {
      toast(`Could not join: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  };

  if (state.kind === 'loading') {
    return (
      <div className={s.center} role="status" aria-label="Checking invite">
        <Spinner />
      </div>
    );
  }
  if (state.kind === 'invalid') {
    return <EmptyState icon="link" title="This invite does not work" description="It may have expired or been revoked. Ask the person who invited you for a new link." action={<Button to="/circles">Go to circles</Button>} />;
  }
  if (state.kind === 'error') {
    return <EmptyState icon="cloud-off" title="Could not check the invite" description={state.message} action={<Button onClick={() => void load()}>Try again</Button>} />;
  }
  if (state.kind === 'member') {
    return <EmptyState icon="check" title="You are already in this circle" action={<Button to={`/circles/${cid}`}>Open circle</Button>} />;
  }
  return (
    <Card variant="tonal" padding="lg" className={s.joinCard}>
      <span className={s.muted}>{state.preview.inviterName} invited you to join</span>
      <h1 className={s.joinName}>{state.preview.circleName}</h1>
      <p className={s.hint}>Members can see each other&apos;s reading progress and prayer requests. You choose what else to share.</p>
      <div className={s.actions}>
        <Button onClick={join} loading={busy}>
          Join circle
        </Button>
        <Button variant="ghost" to="/">
          Not now
        </Button>
      </div>
    </Card>
  );
}
