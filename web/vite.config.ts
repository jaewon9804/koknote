import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // 서버는 이 주소(localhost:5173)에서 온 요청만 받는다. 다른 포트로 밀려 뜨면 실패하게 둔다.
    strictPort: true,
    proxy: {
      // Host 를 localhost:5173 그대로 넘겨 서버의 로컬 확인을 통과한다.
      '/api': { target: 'http://127.0.0.1:8080', changeOrigin: false },
    },
  },
})
