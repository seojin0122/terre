// npm test의 SSR Vite 최적화 캐시와 브라우저 미리보기를 분리한다.
import { defineConfig, mergeConfig } from 'vite';
import base from '../vite.config.ts';

export default mergeConfig(base, defineConfig({ cacheDir: 'node_modules/.vite-evidence-browser' }));
