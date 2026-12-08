import { Navigate, Route, Routes } from 'react-router';
import CatechismDetail from './CatechismDetail';
import CatechismList from './CatechismList';
import Recite from './Recite';
import Review from './Review';

/**
 * Catechisms (docs/catechism.md), mounted at `/catechism/*`:
 *   index            my catechisms, import, review
 *   review?c=        memory review (FSRS + progressive cloze) of catechism and verse cards; `c` = a catechism id or `verses`
 *   :id              one catechism: questions with verse links, memorize, export, publish to a circle
 *   :id/recite       the family drill, Q1 onwards
 */
export default function CatechismRoutes() {
  return (
    <Routes>
      <Route index element={<CatechismList />} />
      <Route path="review" element={<Review />} />
      <Route path=":id" element={<CatechismDetail />} />
      <Route path=":id/recite" element={<Recite />} />
      <Route path="*" element={<Navigate to="/catechism" replace />} />
    </Routes>
  );
}
