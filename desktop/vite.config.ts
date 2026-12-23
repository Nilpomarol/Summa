import path from 'node:path'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: { alias: { '@': path.resolve(import.meta.dirname, 'src') } },
  server: {
    port: 5183,
    strictPort: true,
    // The development service, `gradlew :server:run`, on its invented ledger.
    proxy: { '/api': { target: 'http://127.0.0.1:5184', headers: { Authorization: 'Bearer dev' } } },
  },
})
