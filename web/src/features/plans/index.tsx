import { Route, Routes } from 'react-router';
import { Builder } from './Builder';
import { JoinPlan } from './JoinPlan';
import { PlanDetail } from './PlanDetail';
import { PlansHome } from './PlansHome';

/**
 * Plans, mounted at `/plans/*`: index (following + browse), `new` (custom plan builder), `join` (reading together: paste or open a partner's code), `:planId` (detail / active plan).
 */
export default function PlansRoutes() {
  return (
    <Routes>
      <Route index element={<PlansHome />} />
      <Route path="new" element={<Builder />} />
      <Route path="join" element={<JoinPlan />} />
      <Route path=":planId" element={<PlanDetail />} />
    </Routes>
  );
}
