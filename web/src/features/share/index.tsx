import { useEffect, useRef, useState } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { createNote } from '../../data';
import { validateNoteInput } from '../../data/noteModel';
import { buildSharedNote, clearShare, isEmptyShare, parseShareParams, peekShare, type SharedItem } from '../../lib/share/share';
import { toast } from '../../lib/stores';
import { Button, EmptyState, PageHeader, Spinner } from '../../ui';

/**
 * Web Share Target (`/share?title=&text=&url=`, see manifest `share_target`): "Share to Word" from another app creates a
 * note with what was shared and opens it. A share that arrived before sign-in was stashed and is picked up here.
 */
export default function SharePage() {
  const { user } = useAuth();
  const { search } = useLocation();
  const navigate = useNavigate();
  const started = useRef(false);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  const uid = user?.uid;
  useEffect(() => {
    if (!uid || started.current) return;
    started.current = true;
    const fromUrl = parseShareParams(search);
    const item: SharedItem | null = !isEmptyShare(fromUrl) ? fromUrl : peekShare();
    const note = item ? buildSharedNote(item) : null;
    if (!note) {
      clearShare();
      navigate('/notes/new', { replace: true });
      return;
    }
    const problems = validateNoteInput({ ...note });
    if (problems.length > 0) {
      setError(problems[0] ?? 'Could not save the shared text.');
      return;
    }
    const { id, done } = createNote(uid, { kind: 'free', ...note });
    clearShare();
    toast('Saved to Notes', { kind: 'success' });
    navigate(`/notes/${id}`, { replace: true });
    done.catch(() => toast('Could not sync the shared note yet. It will retry when you are online.', { kind: 'error' }));
  }, [uid, search, navigate, attempt]);

  if (!uid) return <Navigate to="/" replace />;
  if (error) {
    return (
      <>
        <PageHeader title="Share to Word" />
        <EmptyState icon="notes" title="Could not save the shared text" description={error} action={<Button onClick={() => { started.current = false; setError(null); setAttempt((n) => n + 1); }}>Try again</Button>} />
      </>
    );
  }
  return (
    <div style={{ display: 'grid', placeItems: 'center', minHeight: '40dvh' }} role="status" aria-label="Saving the shared note">
      <Spinner size={32} />
    </div>
  );
}
