import process from 'node:process';
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import svgr from 'vite-plugin-svgr';

export default defineConfig({
  plugins: [react(), svgr()],

  server: {
    host: '0.0.0.0',
    port: 5173,

    proxy: {
      '/api': {
        target:
            process.env.REWRITER_API_URL ||
            'http://localhost:8090',
        changeOrigin: true,
      },
    },
  },
});