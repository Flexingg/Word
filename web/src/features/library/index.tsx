import { Navigate, Route, Routes } from 'react-router';
import { LibraryPage } from './LibraryPage';
import { ModuleBookPage } from './ModuleBookPage';

export default function LibraryFeature() {
  return (
    <Routes>
      <Route index element={<LibraryPage />} />
      <Route path="book/:id" element={<ModuleBookPage />} />
      <Route path="book/:id/:section" element={<ModuleBookPage />} />
      <Route path="*" element={<Navigate to="/library" replace />} />
    </Routes>
  );
}
