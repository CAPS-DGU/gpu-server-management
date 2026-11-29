import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The dev server proxies /api to a backend: VITE_API_TARGET, or the deployed one.
// The refresh cookie is Secure; browsers accept it on http://localhost (not 127.0.0.1).
const target = process.env.VITE_API_TARGET ?? 'https://dongguk-gpu.com';

export default defineConfig({
  plugins: [react()],
  // One React for the app and the shared package
  resolve: { dedupe: ['react', 'react-dom', 'react-router-dom', '@tanstack/react-query'] },
  server: {
    port: 5174,
    proxy: { '/api': { target, changeOrigin: true, secure: true } },
  },
  build: { outDir: 'dist', sourcemap: false, chunkSizeWarningLimit: 900 },
});
