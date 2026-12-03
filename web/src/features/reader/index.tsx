import { lazy } from 'react';
import { Navigate, Route, Routes } from 'react-router';
import { readPath } from '../../lib/bible';
import { usePosition } from '../../lib/stores';

const ChapterPlaceholder = lazy(() => import('./ChapterPlaceholder'));

/**
 * Reader, mounted at `/read/*`. Routes (owned by this feature, relative to /read):
 *   index             -> redirects to the last reading position
 *   :book/:chapter    -> the chapter; `:book` is the OSIS id lower-cased (`john`, `1cor`) or a name/alias/number,
 *                        `?v=16` scrolls to a verse. Build links with `readPath({ book, chapter, verse })`.
 * The reader agent replaces ChapterPlaceholder with the real reader.
 */
export default function ReaderRoutes() {
  const pos = usePosition();
  return (
    <Routes>
      <Route index element={<Navigate to={readPath(pos)} replace />} />
      <Route path=":book/:chapter" element={<ChapterPlaceholder />} />
      <Route path="*" element={<Navigate to={readPath({ book: 1, chapter: 1 })} replace />} />
    </Routes>
  );
}
