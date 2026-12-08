import { Navigate, Route, Routes } from 'react-router';
import CircleHome from './CircleHome';
import CirclesList from './CirclesList';
import { PrayersPage } from './Prayers';

/** Circles: /circles (list), /circles/:cid (home), /circles/:cid/prayers. The join link /j/:cid/:token is JoinPage. */
export default function Circles() {
  return (
    <Routes>
      <Route index element={<CirclesList />} />
      <Route path=":cid" element={<CircleHome />} />
      <Route path=":cid/prayers" element={<PrayersPage />} />
      <Route path="*" element={<Navigate to="/circles" replace />} />
    </Routes>
  );
}
