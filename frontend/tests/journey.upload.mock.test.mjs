// 실제 업로드 helper·API·mock 계약을 실행한다. 파일 내용은 9바이트이며 size 메타데이터만 경계값으로 둔다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, api, uploadApi, uploadMaxBytes, defaultMaxBytes;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');

before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, String(value)),
    removeItem: key => storage.delete(key),
  } });
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' },
  });
  ({ api, uploadApi, uploadMaxBytes, UPLOAD_MAX_BYTES: defaultMaxBytes } = await server.ssrLoadModule('/src/lib/api.ts'));
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

function syntheticFile(name, size) {
  const file = new File(['synthetic'], name);
  Object.defineProperty(file, 'size', { value: size });
  return file;
}

for (const [extension, limitMiB] of [['pdf', 500], ['PDF', 500], ['csv', 30], ['xlsx', 30], ['doc', 30], ['docx', 30]]) {
  test(`/uploads mock도 ${extension} ${limitMiB}MiB 경계만 허용하고 초과 자료를 저장하지 않는다`, async () => {
    const limit = limitMiB * 1024 * 1024;
    const name = `boundary.${extension}`;
    assert.equal(defaultMaxBytes, 30 * 1024 * 1024);
    assert.equal(uploadMaxBytes(name), limit);
    const accepted = await uploadApi.upload(syntheticFile(name, limit));
    assert.equal(accepted.fileName, name);
    assert.equal(accepted.sizeBytes, limit);
    await assert.rejects(uploadApi.upload(syntheticFile(name, limit + 1)), error => error.status === 413);
    const next = await uploadApi.upload(syntheticFile(name, 9));
    assert.equal(next.id, accepted.id + 1);
    assert.equal(next.sizeBytes, 9);
  });
}
