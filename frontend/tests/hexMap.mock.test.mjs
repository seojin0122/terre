// 합성 mock 연결 검사. 실HTTP/DB·EPSG:5179 고정 격자/보호종 비식별 검증을 대체하지 않는다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { circle } from '../src/lib/map/geo.ts';
import { hexCells, hexFeature } from '../src/lib/map/hex.ts';
import { readHexParams, readHexResult } from '../src/lib/hexView.ts';

let server, api, siteBody, diagnosisApi;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
const errorStatus = status => error => error.status === status;
const boundary = { type: 'Polygon', coordinates: [[[127.5, 34.94], [127.501, 34.94], [127.501, 34.941], [127.5, 34.94]]] };
const create = patch => api.post('/sites', { name: '68 합성 거리 지도 사업장', lat: 34.94, lng: 127.5,
  industryCode: '20111', energySource: null, areaHa: 12.34, boundary, activityNote: '활동 원문',
  processText: '공정 원문', scaleText: '연산 120만 톤', materialText: '원료 원문', ...patch });
const getParams = async id => readHexParams(await api.get(`/sites/${id}/hex`), id);
const evaluate = async (siteId, p) => {
  const cells = hexCells(circle([p.lng, p.lat], p.radiusKm, 72), p.resolution);
  const raw = await api.post(`/sites/${siteId}/hex`, { cells });
  return { cells, result: readHexResult(raw, cells.map(c => c.id), p) };
};

before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, String(value)),
    removeItem: key => storage.delete(key),
  } });
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' },
  });
  ({ api, siteBody, diagnosisApi } = await server.ssrLoadModule('/src/lib/api.ts'));
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

test('미진단 사업장 GET→실제 H3 생성→POST 결과는 UI 읽기 계약과 전체 셀 ID가 맞는다(mock)', async () => {
  const site = await create();
  assert.equal(await diagnosisApi.latest(site.id), undefined);
  const p = await getParams(site.id);
  assert.equal(p.siteId, site.id);
  assert.equal(p.assessmentId, null);
  assert.equal(p.lat, site.lat); assert.equal(p.lng, site.lng);
  const { cells, result } = await evaluate(site.id, p);
  assert.equal(result.cells.length, cells.length);
  assert.deepEqual(new Set(result.cells.map(c => c.id)), new Set(cells.map(c => c.id)));
  assert.deepEqual(new Set(result.cells.map(c => c.distance)), new Set(['INSIDE', 'WITHIN', 'BEYOND']));
  assert.ok(result.sources.some(s => s.includes('합성')));
  assert.ok(result.speciesAreas.length > 0);
  assert.ok(result.speciesAreas.every(ring => ring.length >= 5 && JSON.stringify(ring[0]) === JSON.stringify(ring.at(-1))));
});

test('합성 고정 외곽은 요청용 H3 칸 축소와 무관하며 요청 ring과 사업장 입력은 변하지 않는다(mock)', async () => {
  const site = await create();
  const p = await getParams(site.id);
  const cells = hexCells(circle([p.lng, p.lat], p.radiusKm, 72), p.resolution).slice(0, 3);
  const original = structuredClone(cells);
  const sitesBefore = storage.get('terre.mock.sites');
  const first = readHexResult(await api.post(`/sites/${site.id}/hex`, { cells }), cells.map(c => c.id), p);
  const reduced = cells.map(c => ({ id: c.id, ring: hexFeature(c, {}).geometry.coordinates[0].slice(0, -1) }));
  const second = readHexResult(await api.post(`/sites/${site.id}/hex`, { cells: reduced }), reduced.map(c => c.id), p);
  assert.deepEqual(first.speciesAreas, second.speciesAreas);
  assert.deepEqual(cells, original);
  assert.equal(storage.get('terre.mock.sites'), sitesBefore);
  assert.deepEqual(await api.get(`/sites/${site.id}`), site);
});

test('과거 진단 여부와 관계없이 현재 사업장 위치의 거리 지도는 열리며 진단 기록을 다시 쓰지 않는다(mock)', async () => {
  const site = await create();
  const a = await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(site, { lng: site.lng + 0.01 }));
  assert.equal((await diagnosisApi.latest(site.id)).stale, true);
  const oldAssessments = storage.get('terre.mock.assessments');
  const p = await getParams(site.id);
  assert.equal(p.lng, site.lng + 0.01);
  await evaluate(site.id, p);
  const after = await diagnosisApi.latest(site.id);
  assert.equal(after.id, a.id); assert.equal(after.stale, true);
  assert.deepEqual(after.input, a.input);
  assert.equal(storage.get('terre.mock.assessments'), oldAssessments);
});

test('없는 사업장과 빈칸·중복 ID·3000초과 요청은 오류이며 성공 결과로 대체하지 않는다(mock)', async () => {
  const site = await create();
  const cell = hexCells(circle([site.lng, site.lat], 1, 72), 8)[0];
  await assert.rejects(() => api.get('/sites/999999999/hex'), errorStatus(404));
  await assert.rejects(() => api.post('/sites/999999999/hex', { cells: [cell] }), errorStatus(404));
  for (const body of [undefined, {}, { cells: [] }, { cells: [cell, cell] },
    { cells: Array.from({ length: 3001 }, (_, i) => ({ ...cell, id: `overflow-${i}` })) }]) {
    await assert.rejects(() => api.post(`/sites/${site.id}/hex`, body), errorStatus(400));
  }
});

test('GET/POST 일시 실패를 그대로 전달하고 재시도하면 같은 현재 위치의 정상 응답을 읽는다(mock)', async () => {
  const site = await create();
  storage.set('terre.mock.failOnce', `GET /sites/${site.id}/hex`);
  await assert.rejects(() => api.get(`/sites/${site.id}/hex`), errorStatus(503));
  const p = await getParams(site.id);
  const cells = hexCells(circle([p.lng, p.lat], p.radiusKm, 72), p.resolution);
  storage.set('terre.mock.failOnce', `POST /sites/${site.id}/hex`);
  await assert.rejects(() => api.post(`/sites/${site.id}/hex`, { cells }), errorStatus(503));
  const result = readHexResult(await api.post(`/sites/${site.id}/hex`, { cells }), cells.map(c => c.id), p);
  assert.equal(result.cells.length, cells.length);
});
