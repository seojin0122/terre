// 실제 API 검사가 아니다. 고객 프로젝트(#67)의 목록 · 상세 · 관측 지점 · 기록 올리기 흐름과 CSV 판정의 개발용 mock 회귀 검사.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server;
let api;
let projectApi;
let ApiError;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');

before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, String(value)),
    removeItem: key => storage.delete(key),
  } });
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' },
  });
  ({ api, projectApi, ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
  await api.post('/auth/login', { email: 'consultant@terre.dev', password: 'synthetic-test' });
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

const now = new Date();
const THIS_MONTH = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
const csv = (text, name = 'obs.csv') => new File([text], name, { type: 'text/csv' });
const rejected = async (promise, status) => {
  const e = await promise.then(() => assert.fail('거절되어야 합니다'), x => x);
  assert.ok(e instanceof ApiError);
  assert.equal(e.status, status);
  return e;
};

test('목록에 기록 수 · 마지막 기록월(올린 달)이 있고, 상세 · 지점은 같은 기록을 센다', async () => {
  const list = await projectApi.list();
  const p1 = list.find(p => p.id === 1);
  assert.equal(p1.records, 5);
  assert.equal(p1.lastRecordMonth, '2026-10');
  assert.equal(list.find(p => p.id === 2).records, 0);
  assert.equal(list.find(p => p.id === 2).lastRecordMonth, null);

  const d = await projectApi.detail(1);
  assert.deepEqual([d.records, d.withCoordinates, d.graded], [5, 4, 2]);
  assert.deepEqual(d.project, p1);
  const noCoord = d.recent.find(r => r.speciesName === '왜가리');
  assert.deepEqual([noCoord.lat, noCoord.lng], [null, null]);
  assert.equal(d.recent.find(r => r.speciesName === '흑두루미').observedOn, '2026-01');
  assert.equal(d.recent.find(r => r.speciesName === '이름모를새').matched, false);

  const pts = await projectApi.points(1);
  assert.equal(pts.withCoordinates, 4);
  assert.equal(pts.points.length, 4);
  assert.deepEqual(pts.points.slice(0, 2).map(p => p.grade), ['I', 'II']); // 보호등급 있는 것 먼저
  assert.ok(!pts.points.some(p => p.speciesName === '왜가리'));
});

test('기록 없는 프로젝트: 상세 0 · 최근 기록 없음 · 지점 없음', async () => {
  const d = await projectApi.detail(2);
  assert.deepEqual([d.records, d.withCoordinates, d.graded, d.recent.length], [0, 0, 0, 0]);
  const pts = await projectApi.points(2);
  assert.deepEqual([pts.withCoordinates, pts.points.length], [0, 0]);
});

test('올리기 성공 뒤 목록 · 상세 · 지점이 새 기록을 반영(따옴표 안 줄바꿈 · 좌표 없는 행 포함)', async () => {
  const saved = await projectApi.uploadObservations(2, csv(
    '종명,위도,경도,관측일,메모\n수달,38.05,128.17,2024-5-7,"첫줄\n둘째줄"\n고라니,,,2024.05,\n이름모를새,38.06,128.18,2024,\n'));
  assert.deepEqual(saved, { saved: true, uploadNo: 1, rows: 3, withCoordinates: 2, withoutCoordinates: 1, graded: 1, unmatched: 1 });

  const p2 = (await projectApi.list()).find(p => p.id === 2);
  assert.equal(p2.records, 3);
  assert.equal(p2.lastRecordMonth, THIS_MONTH); // 관측일(2024-05)이 아니라 올린 달
  const d = await projectApi.detail(2);
  assert.deepEqual([d.records, d.withCoordinates, d.graded], [3, 2, 1]);
  // 행 번호는 엑셀에서 보이는 행(따옴표 안 줄바꿈이 있어도 한 행)
  assert.deepEqual(d.recent.map(r => [r.uploadNo, r.rowNo, r.observedOn]), [[1, 2, '2024-05-07'], [1, 3, '2024-05'], [1, 4, '2024']]);
  const pts = await projectApi.points(2);
  assert.equal(pts.withCoordinates, 2);
  assert.equal(pts.points[0].speciesName, '수달');

  // 두 번째로 올린 파일이 최근 기록 맨 위
  const again = await projectApi.uploadObservations(2, csv('종명,위도,경도,관측일\n삵,,,2025\n'));
  assert.equal(again.uploadNo, 2);
  const d2 = await projectApi.detail(2);
  assert.deepEqual([d2.records, d2.withCoordinates, d2.graded], [4, 2, 2]);
  assert.equal(d2.recent[0].speciesName, '삵');
  assert.equal((await projectApi.points(2)).withCoordinates, 2); // 좌표 없는 행만 올리면 지점 수는 그대로
});

test('mock 판정이 완성본 규칙과 같다: 닫히지 않은 따옴표 거절 · CP949 · 날짜 구분자', async () => {
  const before = (await projectApi.detail(1)).records;
  const e = await rejected(projectApi.uploadObservations(1, csv('종명,위도,경도,관측일,메모\n수달,34.9,127.5,2024-05-17,"닫히지않음\n')), 400);
  assert.equal(e.data.saved, false);
  assert.equal(e.data.errorCount, 1);
  assert.match(e.data.errors[0].reason, /따옴표/);
  assert.equal((await projectApi.detail(1)).records, before); // 아무것도 저장 안 함

  // '종명,위도,경도,관측일\r\n수달,34.9,127.5,2024-05-17\r\n' 을 CP949 로 저장한 바이트
  const cp949 = new Uint8Array([193, 190, 184, 237, 44, 192, 167, 181, 181, 44, 176, 230, 181, 181, 44, 176, 252, 195, 248, 192, 207, 13, 10,
    188, 246, 180, 222, 44, 51, 52, 46, 57, 44, 49, 50, 55, 46, 53, 44, 50, 48, 50, 52, 45, 48, 53, 45, 49, 55, 13, 10]);
  const ok = await projectApi.uploadObservations(1, new File([cp949], 'cp949.csv'));
  assert.equal(ok.rows, 1);
  assert.equal(ok.graded, 1);

  for (const day of ['2024-5-7', '2024/05/17', '2024.05.17']) {
    assert.equal((await projectApi.uploadObservations(1, csv(`종명,위도,경도,관측일\n수달,34.9,127.5,${day}\n`))).rows, 1);
  }
});

test('틀린 행 105개: 앞 100개와 전체 수, 저장 안 함. 따옴표 안 줄바꿈 25,001행은 상한에 안 걸림', async () => {
  const before = (await projectApi.detail(1)).records;
  const e = await rejected(projectApi.uploadObservations(1, csv('종명,위도,경도,관측일\n' + ',,,2024\n'.repeat(105))), 400);
  assert.equal(e.data.errorCount, 105);
  assert.equal(e.data.errors.length, 100);
  assert.equal((await projectApi.detail(1)).records, before);

  const big = await projectApi.uploadObservations(1, csv('종명,위도,경도,관측일,메모\n' + '수달,34.9,127.5,2024-05-17,"첫줄\n둘째줄"\n'.repeat(25_001)));
  assert.equal(big.rows, 25_001);
  assert.equal((await projectApi.detail(1)).records, before + 25_001);
  const pts = await projectApi.points(1);
  assert.equal(pts.points.length, 20_000); // 지도에는 2만 개까지
  assert.ok(pts.withCoordinates > pts.points.length);
});

test('관측 지점 지도: A 성공 → B 실패여도 A 의 점이 남지 않고, B 재시도 성공 때 B 의 점만 찍는다', async () => {
  const { obsMapSlot } = await server.ssrLoadModule('/src/lib/map/obsMapSlot.ts');
  // 하나만 만들어 옮겨 붙이는 실제 지도 대신, 찍힌 점과 지운 횟수만 기억하는 가짜 지도
  const view = { points: [], clears: 0, show(p) { this.points = p; }, clear() { this.clears++; this.points = []; } };
  let created = 0;
  const slot = obsMapSlot();
  const mount = v => v ?? (created++, view);
  const names = () => view.points.map(p => p.speciesName).sort();

  slot.attach(1, mount);
  const a = await projectApi.points(1);
  slot.show(1, a.points);
  assert.ok(view.points.length > 0);
  assert.ok(view.points.every(p => Math.abs(p.lat - 34.9) < 0.1)); // 순천 해룡(1번) 좌표

  // 목록으로 갔다가 B(2번)를 연다. 같은 지도를 다시 붙이지만 A 의 점은 지운다
  slot.attach(2, mount);
  assert.equal(created, 1);
  assert.equal(slot.owner(), 2);
  assert.deepEqual(view.points, []);
  sessionStorage.setItem('terre.mock.failOnce', 'GET /projects/2/observations/points');
  await rejected(projectApi.points(2), 503);
  assert.deepEqual(view.points, []); // 실패해도 A(다른 고객)의 위치를 B 지도처럼 보이지 않는다
  slot.show(1, a.points); // A 의 늦은 응답은 버린다
  assert.deepEqual(view.points, []);

  const b = await projectApi.points(2); // 다시 시도
  slot.show(2, b.points);
  assert.deepEqual(names(), b.points.map(p => p.speciesName).sort());
  assert.ok(view.points.every(p => p.lat > 38)); // 인제 북면(2번) 좌표만

  // 같은 프로젝트를 다시 붙이거나 다시 조회하는 동안에는 지우지 않는다
  const clears = view.clears;
  slot.attach(2, mount);
  assert.equal(view.clears, clears);
  assert.equal(view.points.length, b.points.length);
});

test('없는 프로젝트 404, 조회 실패는 503, 기업 담당자는 상세 · 지점 403', async () => {
  await rejected(projectApi.detail(999), 404);
  await rejected(projectApi.points(999), 404);
  sessionStorage.setItem('terre.mock.failOnce', 'GET /projects/1');
  await rejected(projectApi.detail(1), 503);
  assert.equal((await projectApi.detail(1)).project.id, 1); // 한 번만 실패

  await api.post('/auth/logout');
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
  await rejected(projectApi.detail(1), 403);
  await rejected(projectApi.points(1), 403);
  await rejected(projectApi.list(), 403);
});
