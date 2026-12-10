import { useEffect } from 'react';
import { useLocation, useNavigate } from 'react-router';
import { peekShare } from './share';

/**
 * A share that arrived before sign-in is stashed. When the signed-in app opens somewhere other than `/share` (a sign-in
 * redirect can land on `/`), go to the share page, which saves the note and opens it.
 */
export function useResumeShare(): void {
  const navigate = useNavigate();
  const { pathname } = useLocation();
  useEffect(() => {
    if (pathname !== '/share' && peekShare()) navigate('/share', { replace: true });
    // Only on first load of the signed-in app.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
}
