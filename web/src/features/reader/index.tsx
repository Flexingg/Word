import { lazy } from 'react';
import { Navigate, Route, Routes } from 'react-router';
import { readPath } from '../../lib/bible';
import { usePosition } from '../../lib/stores';

const ReaderScreen = lazy(() => import('./ReaderScreen'));

/**
 * Reader, mounted at `/read/*`. Routes (owned by this feature, relative to /read):
 *   index             -> redirects to the last reading position
 *   :book/:chapter    -> the chapter; `:book` is the OSIS id lower-cased (`john`, `1cor`) or a name/alias/number,
 *                        `?v=16` scrolls to a verse. Build links with `readPath({ book, chapter, verse })`.
 * Verse selection, lexicon, picker and the rest live in ReaderScreen and its sheets.
 */
export default function ReaderRoutes() {
  const pos = usePosition();
  return (
    <Routes>
      <Route index element={<Navigate to={readPath(pos)} replace />} />
      <Route path=":book/:chapter" element={<ReaderScreen />} />
      <Route path="*" element={<Navigate to={readPath({ book: 1, chapter: 1 })} replace />} />
    </Routes>
  );
}
