import './shared/styles/tokens.css';
import './shared/styles/global.css';
import './shared/ui/components.css';
import { createPrototypeRuntime } from './mock/runtime.ts';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './app/App.tsx';

const rootEl = document.getElementById('root');
if (!rootEl) {
  throw new Error('Không tìm thấy phần tử #root.');
}

createRoot(rootEl).render(
  <StrictMode>
    <App runtime={createPrototypeRuntime()} />
  </StrictMode>,
);
