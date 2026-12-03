import { Route, Routes } from 'react-router';
import { Builder } from './Builder';
import { PlanDetail } from './PlanDetail';
import { PlansHome } from './PlansHome';

/**
 * Plans, mounted at `/plans/*`: index (following + browse), `new` (custom plan builder), `:planId` (detail / active plan).
 */
export default function PlansRoutes() {
  return (
    <Routes>
      <Route index element={<PlansHome />} />
      <Route path="new" element={<Builder />} />
      <Route path=":planId" element={<PlanDetail />} />
    </Routes>
  );
}
