import { Navigate, Route, Routes } from 'react-router';
import MemoryDeck from './MemoryDeck';

/**
 * Memory verses (Android `feature/memory`), mounted at `/memory/*`:
 *   index    the verse deck: search, filters, add by reference, reset / remove, CSV export
 *   review   the memory review: the catechism review screen limited to verse cards (shared FSRS + cloze engine)
 */
export default function MemoryRoutes() {
  return (
    <Routes>
      <Route index element={<MemoryDeck />} />
      <Route path="review" element={<Navigate to="/catechism/review?c=verses" replace />} />
      <Route path="*" element={<Navigate to="/memory" replace />} />
    </Routes>
  );
}
