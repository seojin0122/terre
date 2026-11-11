import { defineConfig, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';
import { copyFileSync, existsSync, mkdirSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

// MapLibre 지도 계산용 워커 파일은 손대지 않은 원본 그대로 public/ 에 복사해 쓴다.
// (개발 서버가 node_modules 파일을 변환하면서 워커 안에 화면용 코드를 끼워 넣으면 워커가 실패한다.
//  복사본은 .gitignore 에 있고, 빌드 때도 이 단계가 먼저 돌아 dist/ 에 들어간다)
function maplibreWorker(): Plugin {
  const src = fileURLToPath(new URL('./node_modules/maplibre-gl/dist/maplibre-gl-worker.mjs', import.meta.url));
  const dir = fileURLToPath(new URL('./public/', import.meta.url));
  const dst = `${dir}maplibre-gl-worker.mjs`;
  return {
    name: 'terre-maplibre-worker',
    config() {
      mkdirSync(dir, { recursive: true });
      if (!existsSync(dst) || !readFileSync(dst).equals(readFileSync(src))) copyFileSync(src, dst);
    },
  };
}

// 화면 아래 '서비스 정보'의 버전. 선언은 src/renewal/env.d.ts 에 있다.
const pkg = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8')) as { version: string };

// 개발 중에는 /api 요청을 백엔드(8080)로 넘긴다. 같은 주소로 보이므로 로그인 쿠키가 그대로 오간다.
// 배포에서는 nginx.conf 가 같은 일을 한다.
export default defineConfig({
  plugins: [react(), maplibreWorker()],
  define: { __APP_VERSION__: JSON.stringify(pkg.version) },
  server: {
    port: 5173,
    strictPort: true,
    proxy: { '/api': process.env.VITE_API_PROXY_TARGET ?? 'http://localhost:8080' },
  },
});
