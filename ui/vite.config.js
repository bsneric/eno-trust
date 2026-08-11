import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api/provider': {
        target: 'http://localhost:19193',
        changeOrigin: true,
        rewrite: (path) => '/management' + path.replace(/^\/api\/provider/, '')
      },
      '/api/consumer': {
        target: 'http://localhost:29193',
        changeOrigin: true,
        rewrite: (path) => '/management' + path.replace(/^\/api\/consumer/, '')
      }
    }
  }
})
