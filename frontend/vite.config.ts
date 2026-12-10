import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  // Dev only: forward REST calls to the Spring Boot backend.
  server: { proxy: { '/api': 'http://localhost:8080' } },
})
