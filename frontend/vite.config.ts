import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // Matches BACKEND_PORT in .env.example, so npm run dev works beside the Docker stack.
    proxy: { '/api': process.env.BACKEND_ORIGIN ?? 'http://localhost:8081' },
  },
  test: { environment: 'jsdom', setupFiles: './src/testWorker.ts' },
})
