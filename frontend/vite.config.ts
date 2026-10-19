import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// 개발 중에는 /api 요청을 백엔드(8080)로 넘긴다. 같은 주소로 보이므로 로그인 쿠키가 그대로 오간다.
// 배포에서는 nginx.conf 가 같은 일을 한다.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy: { '/api': 'http://localhost:8080' },
  },
});
