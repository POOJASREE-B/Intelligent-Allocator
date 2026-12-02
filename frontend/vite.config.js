/// <reference types="vitest" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// In development the browser talks only to Vite (same origin), which forwards /api to the backend. That removes CORS and
// "Network Error" from the picture whichever port Vite ends up on. Override the target with VITE_PROXY_TARGET.
const proxyTarget = process.env.VITE_PROXY_TARGET || 'http://127.0.0.1:8080'

export default defineConfig({
  plugins: [react()],
  server: { port: 3000, strictPort: true, host: true, proxy: { '/api': { target: proxyTarget, changeOrigin: true } } },
  preview: { port: 3000, host: true, proxy: { '/api': { target: proxyTarget, changeOrigin: true } } },
  build: {
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (/node_modules[\\/](react|react-dom|react-router|react-router-dom|scheduler)[\\/]/.test(id)) return 'vendor-react'
        },
      },
    },
  },
  test: { environment: 'jsdom', globals: true, setupFiles: ['./src/test/setup.js'], css: false },
})
