import { defineConfig } from 'vite';
import { fileURLToPath } from 'node:url';

export default defineConfig({
  root: fileURLToPath(new URL('.', import.meta.url)),
  cacheDir: fileURLToPath(new URL('./.cache', import.meta.url)),
  esbuild: { jsx: 'automatic' },
  server: {
    host: '127.0.0.1', port: 5193, strictPort: true,
    fs: { allow: [fileURLToPath(new URL('../..', import.meta.url))] },
  },
  build: { outDir: 'dist', emptyOutDir: true },
});
