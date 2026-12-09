import { Navigate, Route, Routes } from 'react-router';
import { BookReaderPage } from './BookReaderPage';
import { LibraryPage } from './LibraryPage';

export default function BooksFeature() {
  return (
    <Routes>
      <Route index element={<LibraryPage />} />
      <Route path=":bookId" element={<BookReaderPage />} />
      <Route path=":bookId/:section" element={<BookReaderPage />} />
      <Route path="*" element={<Navigate to="/books" replace />} />
    </Routes>
  );
}
