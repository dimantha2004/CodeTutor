import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  // Dev only: forward REST calls and the GitHub sign-in round trip to the Spring Boot backend.
  // changeOrigin stays false so the Host header remains localhost:5173 and GitHub redirects back here.
  server: {
    proxy: Object.fromEntries(
      ['/api', '/oauth2', '/login/oauth2'].map((path) => [path, { target: 'http://localhost:8080', changeOrigin: false }]),
    ),
  },
})
