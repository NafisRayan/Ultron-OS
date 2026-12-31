/* Modified for new-app: second page of the app (ultron.html), shown inside the JARVIS shell.
 * Was main.tsx. Uses an in-memory router, and drops analytics. */
// Must stay the first import: fills in crypto.randomUUID before any module uses it.
import './lib/polyfills';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter, Route, Routes } from 'react-router';
import { ErrorBoundary } from './components/ErrorBoundary';
import App from './App';
import { OpenChat } from './components/OpenChat';
import { UltronPage } from './pages/UltronPage';
import { initApiBase } from './lib/api';
import { onPhone } from './lib/phone';
import { installConsoleCapture } from './lib/errorReport';
import './index.css';
import './ultron-theme.css';

installConsoleCapture();

function applyTheme() {
  try {
    const raw = localStorage.getItem('openjarvis-settings');
    const settings = raw ? JSON.parse(raw) : {};
    const theme = settings.theme || 'system';
    if (theme === 'dark') {
      document.documentElement.classList.add('dark');
      document.documentElement.classList.remove('light');
    } else if (theme === 'light') {
      document.documentElement.classList.add('light');
      document.documentElement.classList.remove('dark');
    }
  } catch { /* use system default */ }
}

/** On a phone the voice screen needs no desktop setup around it. */
function PhoneApp() {
  return (
    <Routes>
      <Route path="ultron" element={<UltronPage />} />
      <Route path="*" element={<OpenChat />} />
    </Routes>
  );
}

applyTheme();

const query = new URLSearchParams(window.location.search);
const view = query.get('view') ?? 'ultron';
const start = view === 'chat' ? '/classic' : `/${view}`;
if (query.has('embed')) document.documentElement.classList.add('embedded', `view-${view}`);

// Fetch the API base URL from the Tauri backend before rendering.
// This ensures ULTRON_PORT is defined in one place (the Rust backend).
// In non-Tauri environments this is a no-op.
initApiBase().finally(() => {
  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <ErrorBoundary>
        <MemoryRouter initialEntries={[start]}>
            {onPhone() && view === 'ultron' ? <PhoneApp /> : <App />}
        </MemoryRouter>
      </ErrorBoundary>
    </StrictMode>,
  );
});
