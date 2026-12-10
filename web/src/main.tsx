import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router';
import { AuthProvider } from './auth/AuthContext';
import { App } from './App';
import './styles/base.css';
import { registerServiceWorker } from './lib/pwa';
import { openSheet, closeSheet, player, toast, positionStore } from './lib/stores';

// Dev/e2e hook: lets tests (and the console) drive the shared stores. Not present in production builds.
if (import.meta.env.DEV) {
  (window as unknown as { __word: unknown }).__word = { openSheet, closeSheet, player, toast, positionStore };
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <AuthProvider>
        <App />
      </AuthProvider>
    </BrowserRouter>
  </StrictMode>,
);

registerServiceWorker();
void import('./lib/offline').then((m) => m.startOfflineAutoUpdate());
