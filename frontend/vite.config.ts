import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  // Dev only: forward REST calls and the GitHub sign-in round trip to the Spring Boot backend.
  // changeOrigin stays false so the Host header remains localhost:5173 and GitHub redirects back here.
  server: {
    // Always 5173: the Google and GitHub redirect URIs are registered for it. If another dev server holds the
    // port, fail loudly instead of moving to 5174, where sign-in fails with redirect_uri_mismatch.
    port: 5173,
    strictPort: true,
    proxy: Object.fromEntries(
      ['/api', '/oauth2', '/login/oauth2'].map((path) => [path, { target: 'http://localhost:8080', changeOrigin: false }]),
    ),
  },
})
