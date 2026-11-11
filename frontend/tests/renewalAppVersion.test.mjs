import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { resolveConfig } from 'vite';

const root = fileURLToPath(new URL('..', import.meta.url));
const pkg = JSON.parse(readFileSync(new URL('../package.json', import.meta.url), 'utf8'));

test('서비스 정보에 쓰는 버전 값을 빌드 설정이 package.json 버전으로 채운다', async () => {
  const config = await resolveConfig({ root, configFile: fileURLToPath(new URL('../vite.config.ts', import.meta.url)), logLevel: 'silent' }, 'build');
  assert.equal(config.define?.__APP_VERSION__, JSON.stringify(pkg.version));
});

test('화면 코드가 쓰는 버전 이름은 타입 선언과 같은 이름이다', () => {
  const common = readFileSync(new URL('../src/renewal/components/Common.tsx', import.meta.url), 'utf8');
  const declared = readFileSync(new URL('../src/renewal/env.d.ts', import.meta.url), 'utf8');
  assert.match(common, /__APP_VERSION__/);
  assert.match(declared, /declare const __APP_VERSION__: string;/);
});
