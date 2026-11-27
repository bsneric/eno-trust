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
      },
      // 国标接口在连接器的业务端口（19191 / 29191），路径前缀是 /api，
      // 与管理面的 /management 不是同一套；这里按实例各配一条。
      '/api/gb-provider': {
        target: 'http://localhost:19191',
        changeOrigin: true,
        rewrite: (path) => '/api' + path.replace(/^\/api\/gb-provider/, '')
      },
      '/api/gb-consumer': {
        target: 'http://localhost:29191',
        changeOrigin: true,
        rewrite: (path) => '/api' + path.replace(/^\/api\/gb-consumer/, '')
      }
    }
  }
})
