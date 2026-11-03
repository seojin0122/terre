// 실제 API 검사가 아니다. 관리자 서비스 설정(#98)의 판단 규칙(serviceSettings.ts)과
// #97 계약 모양의 개발용 mock(설정 저장 · 재조회 · 권한 · 검증, 설정대로 바뀌는 종 카드 응답)을 검사한다. 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server;
let api;
let adminServiceSettingsApi;
let ApiError;
let rules;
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
  ({ api, adminServiceSettingsApi, ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
  rules = await server.ssrLoadModule('/src/lib/serviceSettings.ts');
});

const login = email => api.post('/auth/login', { email, password: 'synthetic-test' });

beforeEach(async () => {
  storage.clear();
  await login('admin@terre.dev');
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

const rejected = async (promise, status, code) => {
  const e = await promise.then(() => assert.fail('거절되어야 합니다'), x => x);
  assert.ok(e instanceof ApiError);
  assert.equal(e.status, status);
  if (code !== undefined) assert.equal(e.code, code);
  return e;
};
const BASE = ['ktsn', 'koreanName', 'scientificName', 'taxonGroup'];
const ORDER = 'source.00000000000000000a01';
const FAMILY = 'source.00000000000000000a02';
const body = extra => ({
  paywallEnabled: false, freeIssueGroups: ['FIRST'], freeIssueLimit: 3,
  speciesFieldsByRole: { CORP: [...BASE], CONSULTANT: [...BASE], ADMIN: [...BASE] }, ...extra,
});
const cards = () => api.get('/regions/species?codes=46150');

// ── 화면 규칙 ─────────────────────────────────────────────

test('그룹: 전체를 고르면 다른 그룹을 풀고, 다른 그룹을 고르면 전체를 푼다. 순서는 그룹 순서로 맞춘다', () => {
  assert.deepEqual(rules.toggleGroup(['FIRST', 'CHECK'], 'ALL'), ['ALL']);
  assert.deepEqual(rules.toggleGroup(['ALL'], 'REFERENCE'), ['REFERENCE']);
  assert.deepEqual(rules.toggleGroup(['REFERENCE'], 'FIRST'), ['FIRST', 'REFERENCE']);
  assert.deepEqual(rules.toggleGroup(['FIRST', 'CHECK'], 'FIRST'), ['CHECK']);
});

test('표시 항목: 켜고 끄면 고를 수 있는 목록 순서로 맞추고, 목록에 없는 키는 남기지 않는다', () => {
  const available = [...BASE, ORDER].map(key => ({ key }));
  assert.deepEqual(rules.toggleField(['taxonGroup'], 'ktsn', available), ['ktsn', 'taxonGroup']);
  assert.deepEqual(rules.toggleField(['ktsn', ORDER], 'ktsn', available), [ORDER]);
  assert.deepEqual(rules.toggleField(['gone', 'ktsn'], 'koreanName', available), ['ktsn', 'koreanName']);
});

test('입력 검사: 그룹 없음 · 0~1,000 밖 · 소수 · 빈칸을 막고, 무료 제한이 꺼져 있어도 본다', () => {
  const form = extra => ({ paywallEnabled: false, groups: ['FIRST'], limit: '3', fields: { CORP: [], CONSULTANT: [], ADMIN: [] }, ...extra });
  assert.deepEqual(rules.formProblems(form()), {});
  assert.deepEqual(rules.formProblems(form({ limit: ' 0 ' })), {});
  assert.deepEqual(rules.formProblems(form({ limit: '1000' })), {});
  for (const limit of ['', '-1', '1001', '2.5', '1e2']) assert.equal(rules.formProblems(form({ limit })).limit, 'limitInvalid', limit);
  assert.equal(rules.formProblems(form({ groups: [] })).groups, 'groupsRequired');
  assert.deepEqual(rules.requestBody(form({ limit: ' 7 ', paywallEnabled: true })), {
    paywallEnabled: true, freeIssueGroups: ['FIRST'], freeIssueLimit: 7, speciesFieldsByRole: { CORP: [], CONSULTANT: [], ADMIN: [] },
  });
});

test('바뀐 내용 판단: 서버 값 그대로면 false, 한 역할의 항목 하나 · 건수 하나만 바꿔도 true', () => {
  const saved = { ...body(), availableSpeciesFields: [], status: 'AVAILABLE' };
  const form = rules.formOf(saved);
  assert.equal(rules.isChanged(form, saved), false);
  assert.equal(rules.isChanged({ ...form, limit: ' 3 ' }, saved), false, '앞뒤 공백만 다르면 같은 값이다');
  assert.equal(rules.isChanged({ ...form, limit: '4' }, saved), true);
  assert.equal(rules.isChanged({ ...form, fields: { ...form.fields, CONSULTANT: ['ktsn'] } }, saved), true);
});

// ── 가짜 API: 관리자 설정 ─────────────────────────────────────

test('설정이 없으면 기본값: 전체 무료(FIRST 3건 보관) · 역할마다 기본 4개 · 고를 수 있는 항목은 기본 4개 + 원본 열', async () => {
  const s = await adminServiceSettingsApi.get();
  assert.equal(s.status, 'AVAILABLE');
  assert.equal(s.paywallEnabled, false);
  assert.deepEqual(s.freeIssueGroups, ['FIRST']);
  assert.equal(s.freeIssueLimit, 3);
  assert.deepEqual(s.speciesFieldsByRole, { CORP: BASE, CONSULTANT: BASE, ADMIN: BASE });
  assert.deepEqual(s.availableSpeciesFields.map(f => f.key), [...BASE, ORDER, FAMILY]);
});

test('저장하면 저장된 값을 돌려주고, 다시 받아도 같다', async () => {
  const next = body({ paywallEnabled: true, freeIssueGroups: ['FIRST', 'CHECK'], freeIssueLimit: 0,
    speciesFieldsByRole: { CORP: ['koreanName', FAMILY], CONSULTANT: [], ADMIN: [...BASE, ORDER] } });
  const saved = await adminServiceSettingsApi.update(next);
  assert.equal(saved.status, 'AVAILABLE');
  const again = await adminServiceSettingsApi.get();
  for (const s of [saved, again]) {
    assert.equal(s.paywallEnabled, true);
    assert.deepEqual(s.freeIssueGroups, ['FIRST', 'CHECK']);
    assert.equal(s.freeIssueLimit, 0);
    assert.deepEqual(s.speciesFieldsByRole, next.speciesFieldsByRole);
  }
});

test('관리자가 아니면 조회 · 저장 모두 403 이고, 입력이 틀려도 권한 오류가 먼저다', async () => {
  for (const email of ['corp@terre.dev', 'consultant@terre.dev']) {
    await login(email);
    await rejected(adminServiceSettingsApi.get(), 403, 'FORBIDDEN');
    await rejected(adminServiceSettingsApi.update({}), 403, 'FORBIDDEN');
  }
  await login('admin@terre.dev');
  assert.equal((await adminServiceSettingsApi.get()).paywallEnabled, false, '거절된 요청은 저장하지 않는다');
});

test('서버 검증과 같은 400: 전체+다른 그룹 · 해당 없음 · 범위 밖 · 소수 건수 · 역할 빠짐 · 모르는 키 · 중복 키. 거절 뒤 값은 그대로', async () => {
  await adminServiceSettingsApi.update(body({ freeIssueLimit: 5 }));
  const bad = [
    [body({ freeIssueGroups: ['ALL', 'FIRST'] }), '무료 그룹'],
    [body({ freeIssueGroups: ['NOT_RELEVANT'] }), '무료 그룹'],
    [body({ freeIssueGroups: [] }), '무료 그룹'],
    [body({ freeIssueLimit: 1001 }), '무료 그룹'],
    [body({ freeIssueLimit: -1 }), '무료 그룹'],
    [body({ freeIssueLimit: 2.5 }), '무료 그룹'],
    [body({ paywallEnabled: null }), '무료 그룹'],
    [body({ speciesFieldsByRole: { CORP: BASE, CONSULTANT: BASE } }), '역할별 표시 항목'],
    [body({ speciesFieldsByRole: { CORP: ['source.ffffffffffffffffffff'], CONSULTANT: BASE, ADMIN: BASE } }), '역할별 표시 항목'],
    [body({ speciesFieldsByRole: { CORP: ['ktsn', 'ktsn'], CONSULTANT: BASE, ADMIN: BASE } }), '역할별 표시 항목'],
  ];
  for (const [b, msg] of bad) {
    const e = await rejected(adminServiceSettingsApi.update(b), 400, 'INVALID_REQUEST');
    assert.ok(e.message.includes(msg), `${JSON.stringify(b)} → ${e.message}`);
  }
  assert.equal((await adminServiceSettingsApi.get()).freeIssueLimit, 5);
});

// ── 가짜 API: 설정대로 바뀌는 종 카드 ─────────────────────────────

test('기본 설정의 카드: 기본 4개가 displayFields 로 오고 평면 필드에도 있다', async () => {
  await login('corp@terre.dev');
  const [c] = await cards();
  assert.deepEqual(c.displayFields.map(f => f.key), BASE);
  assert.equal(c.koreanName, c.displayFields[1].value);
  assert.ok(c.scientificName && c.taxonGroup && c.ktsn);
});

test('관리자가 바꾸면 다음 조회부터 역할마다 바뀐다: 뺀 기본 항목은 키째 빠지고 고른 원본 열이 순서대로 붙는다', async () => {
  await adminServiceSettingsApi.update(body({ speciesFieldsByRole: { CORP: ['koreanName', FAMILY], CONSULTANT: [], ADMIN: BASE } }));
  await login('corp@terre.dev');
  const [corp] = await cards();
  assert.deepEqual(corp.displayFields.map(f => [f.key, f.label]), [['koreanName', '국명'], [FAMILY, '과']]);
  assert.ok(corp.displayFields[1].value);
  for (const k of ['ktsn', 'scientificName', 'taxonGroup']) assert.ok(!(k in corp), `${k} 는 응답에 없다`);
  assert.ok('grade' in corp, '등급 · 사진은 표시 설정과 따로 남는다');

  await login('consultant@terre.dev');
  const [consultant] = await cards();
  assert.deepEqual(consultant.displayFields, []);
  for (const k of BASE) assert.ok(!(k in consultant), `${k} 는 응답에 없다`);
});

test('설정이 손상되면 관리자 조회는 INVALID(무료 기업 닫힘 · 항목 비움)이고 카드는 빈 객체로 온다. 다시 저장하면 돌아온다', async () => {
  storage.set('terre.mock.serviceSettings', '{손상');
  const s = await adminServiceSettingsApi.get();
  assert.equal(s.status, 'INVALID');
  assert.equal(s.paywallEnabled, true);
  assert.deepEqual(s.freeIssueGroups, []);
  assert.deepEqual(s.speciesFieldsByRole, { CORP: [], CONSULTANT: [], ADMIN: [] });
  await login('corp@terre.dev');
  assert.ok((await cards()).every(c => Object.keys(c).length === 0));

  await login('admin@terre.dev');
  assert.equal((await adminServiceSettingsApi.update(body())).status, 'AVAILABLE');
  await login('corp@terre.dev');
  assert.deepEqual((await cards())[0].displayFields.map(f => f.key), BASE);
});
