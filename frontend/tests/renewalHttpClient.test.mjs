import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router';

let server, createHttpClient, ApiError, docai, api, DocumentEntry, mapStyle;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', logLevel: 'silent' });
  ({ createHttpClient, ApiError } = await server.ssrLoadModule('/src/renewal/lib/httpClient.ts'));
  ({ docai } = await server.ssrLoadModule('/src/renewal/lib/docai.ts'));
  ({ api } = await server.ssrLoadModule('/src/renewal/lib/api.ts'));
  ({ DocumentEntry } = await server.ssrLoadModule('/src/renewal/components/DocumentEntry.tsx'));
  mapStyle = await server.ssrLoadModule('/src/renewal/lib/map/style.ts');
});
after(async () => { await server?.close(); });

const json = (body, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

test('리뉴얼 업무 요청은 별도 호환 경로를 사용한다', async () => {
  const calls = [];
  const client = createHttpClient(async (url, init) => { calls.push({ url, init }); return json({ id: 12 }); });
  assert.deepEqual(await client.request('GET', '/sites/12?scope=one'), { id: 12 });
  assert.equal(calls[0].url, '/api/v1/renewal/sites/12?scope=one');
  assert.equal(calls[0].init.credentials, 'same-origin');
});

test('로그인·가입·로그아웃은 기존 쿠키 Path에 맞는 인증 경로를 유지한다', async () => {
  const calls = [];
  const client = createHttpClient(async (url, init) => { calls.push([url, init.method]); return new Response(null, { status: 204 }); });
  for (const action of ['login', 'signup', 'logout']) await client.request('POST', `/auth/${action}`, {});
  assert.deepEqual(calls.map(c => c[0]), ['/api/v1/auth/login', '/api/v1/auth/signup', '/api/v1/auth/logout']);
});

test('리뉴얼 조회의 401은 기존 refresh 경로로 한 번 갱신하고 같은 조회를 재시도한다', async () => {
  const calls = [];
  let unauthorized = 0;
  const client = createHttpClient(async url => {
    calls.push(url);
    if (url === '/api/v1/auth/refresh') return new Response(null, { status: 204 });
    return calls.length === 1 ? json({ code: 'ACCESS_EXPIRED' }, 401) : json({ ready: true });
  });
  client.setUnauthorizedHandler(() => unauthorized++);
  assert.deepEqual(await client.request('GET', '/me'), { ready: true });
  assert.deepEqual(calls, ['/api/v1/renewal/me', '/api/v1/auth/refresh', '/api/v1/renewal/me']);
  assert.equal(unauthorized, 0);
});

test('재발급 저장소 장애를 로그아웃으로 바꾸지 않는다', async () => {
  let unauthorized = 0;
  const client = createHttpClient(async url => url.endsWith('/auth/refresh')
    ? json({ code: 'AUTH_UNAVAILABLE', message: '인증 저장소 오류' }, 503) : json({}, 401));
  client.setUnauthorizedHandler(() => unauthorized++);
  await assert.rejects(client.request('GET', '/sites'), e => e instanceof ApiError && e.status === 503 && e.code === 'AUTH_UNAVAILABLE');
  assert.equal(unauthorized, 0);
});

test('원본 파일 요청도 리뉴얼 호환 경로와 쿠키를 사용한다', async () => {
  let called;
  const client = createHttpClient(async (url, init) => { called = [url, init.credentials]; return new Response('file'); });
  const result = await client.file('/site-materials/files/9/content');
  assert.equal(await result.blob.text(), 'file');
  assert.deepEqual(called, ['/api/v1/renewal/site-materials/files/9/content', 'same-origin']);
});

test('복수 PDF 중 고른 파일 번호를 쪽수 확인과 분석 요청에 함께 보낸다', async () => {
  const get = api.get, post = api.post;
  const calls = [];
  api.get = async path => { calls.push(['GET', path]); return {}; };
  api.post = async (path, body) => { calls.push(['POST', path, body]); return {}; };
  try {
    await docai.pagesInfo(7, 93);
    await docai.request(7, 'TNFD', undefined, 93);
    assert.deepEqual(calls, [
      ['GET', '/materials/7/pages-info?fileId=93'],
      ['POST', '/materials/7/analyses', { framework: 'TNFD', indicatorIds: null, fileId: 93 }],
    ]);
    assert.equal(docai.pageUrl(5, 12), '/api/v1/renewal/analyses/5/pages/12');
  } finally { api.get = get; api.post = post; }
});

test('보고서의 문서 입구는 선택한 사업장을 유지한 실제 문서 목록으로 이어진다', () => {
  const html = renderToStaticMarkup(createElement(MemoryRouter, null,
    createElement(DocumentEntry, { corp: true, siteId: 23, siteName: '기업 사업장' })));
  assert.ok(html.includes('/materials?kind=DOCUMENT&amp;site=23'));
  assert.ok(html.includes('기업 사업장 문서 보기'));
  assert.ok(html.includes('원문과 비교한 뒤'));
  assert.ok(!html.includes('/screenings'));
});

test('기업 담당자에게만 문서 등록 입구를 제공하고 다른 역할에는 보고서 확인 범위를 안내한다', () => {
  const html = renderToStaticMarkup(createElement(MemoryRouter, null,
    createElement(DocumentEntry, { corp: false, siteId: null })));
  assert.ok(html.includes('해당 기업 담당자가 진행합니다'));
  assert.ok(!html.includes('href="/materials'));
});

test('벡터·고도 타일은 기존 공개 경로로 요청하여 nginx의 캐시 정책을 유지한다', () => {
  const previous = Object.getOwnPropertyDescriptor(globalThis, 'location');
  Object.defineProperty(globalThis, 'location', { value: new URL('https://terre.example'), configurable: true });
  try {
    const sources = mapStyle.baseStyle().sources;
    assert.deepEqual(sources.protected.tiles, ['https://terre.example/api/v1/tiles/protected/{z}/{x}/{y}.mvt']);
    assert.deepEqual(sources.sgg.tiles, ['https://terre.example/api/v1/tiles/sgg/{z}/{x}/{y}.mvt']);
    assert.deepEqual(sources.emd.tiles, ['https://terre.example/api/v1/tiles/emd/{z}/{x}/{y}.mvt']);
    assert.deepEqual(mapStyle.demSource().tiles, ['https://terre.example/api/v1/tiles/dem/{z}/{x}/{y}.png']);
  } finally {
    if (previous) Object.defineProperty(globalThis, 'location', previous); else delete globalThis.location;
  }
});

test('보호지역 버전 갱신도 기존 타일 경로를 사용하고 버전 쿼리를 보존한다', () => {
  assert.equal(mapStyle.mapTileUrl('protected', 'https://terre.example', 'version-2'),
    'https://terre.example/api/v1/tiles/protected/{z}/{x}/{y}.mvt?v=version-2');
});
