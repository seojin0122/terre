// 관리자 표시 설정(#98) → 개발용 mock 의 종 카드 응답 → 실제 보호종 카드 컴포넌트(RegionSummary 의 Species)의 서버 렌더 결과를 검사한다.
// 실제 API · 브라우저 클릭 · 레이아웃 검사는 아니다. 지도 context 대신 카드 배열을 직접 넘기고, 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server, api, adminServiceSettingsApi, Species;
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
  ({ api, adminServiceSettingsApi } = await server.ssrLoadModule('/src/lib/api.ts'));
  ({ Species } = await server.ssrLoadModule('/src/analysis/RegionSummary.tsx'));
});

beforeEach(async () => {
  storage.clear();
  await login('admin@terre.dev');
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

const login = email => api.post('/auth/login', { email, password: 'synthetic-test' });
const BASE = ['ktsn', 'koreanName', 'scientificName', 'taxonGroup'];
const FAMILY = 'source.00000000000000000a02';
const save = fields => adminServiceSettingsApi.update({
  paywallEnabled: false, freeIssueGroups: ['FIRST'], freeIssueLimit: 3,
  speciesFieldsByRole: { CORP: BASE, CONSULTANT: BASE, ADMIN: BASE, ...fields },
});
const D = { species: { note: '합성 안내 문구' } };
const html = cards => renderToStaticMarkup(createElement(Species, { d: D, cards, error: null }));
/** 순천시(46150) 카드를 email 계정으로 받아 그린다. 첫 카드는 수달(s1) */
const cardsAs = async email => { await login(email); return api.get('/regions/species?codes=46150'); };
const firstCard = markup => markup.split('class="sp"')[1] ?? '';
const infoRows = markup => [...markup.matchAll(/<dt>([^<]*)<\/dt><dd>([^<]*)<\/dd>/g)].map(m => [m[1], m[2]]);

test('기본 4개: 종 번호 · 국명 · 학명 · 분류군을 라벨과 값으로, 받은 순서대로 그린다', async () => {
  const out = html(await cardsAs('corp@terre.dev'));
  assert.deepEqual(infoRows(firstCard(out)), [['종 번호', 's1'], ['국명', '수달'], ['학명', 'Lutra lutra'], ['분류군', '포유류']]);
  assert.ok(firstCard(out).includes('<b title="수달">수달</b>'));
  assert.ok(firstCard(out).includes('멸종위기 야생생물 Ⅰ급'));
});

test('국명 · 종 번호를 숨기고 학명 · 원본 "과" 를 고르면 그 둘만 보이고, 이름 칸은 대체 표제를 쓴다. 숨긴 값은 되살리지 않는다', async () => {
  await save({ CORP: ['scientificName', FAMILY] });
  const out = html(await cardsAs('corp@terre.dev'));
  const card = firstCard(out);
  assert.deepEqual(infoRows(card), [['학명', 'Lutra lutra'], ['과', '족제비과']]);
  assert.ok(card.includes('<b title="보호종">보호종</b>'));
  assert.ok(!out.includes('수달'), '숨긴 국명은 화면 어디에도 없다');
  assert.ok(!out.includes('>s1<'), '숨긴 종 번호는 화면 어디에도 없다');
});

test('역할마다 다른 선택이 그대로 보인다(기업 담당자: 분류군 / 컨설턴트: 국명 · 과)', async () => {
  await save({ CORP: ['taxonGroup'], CONSULTANT: ['koreanName', FAMILY] });
  assert.deepEqual(infoRows(firstCard(html(await cardsAs('corp@terre.dev')))), [['분류군', '포유류']]);
  assert.deepEqual(infoRows(firstCard(html(await cardsAs('consultant@terre.dev')))), [['국명', '수달'], ['과', '족제비과']]);
});

test('정상 선택 0개: 카드는 남고(사진 · 등급) 분류 정보 목록만 없다. INVALID 빈 객체와 구분한다', async () => {
  await save({ CORP: [] });
  const cards = await cardsAs('corp@terre.dev');
  assert.ok(cards.every(c => Object.keys(c).length > 0));
  const out = html(cards);
  assert.equal(out.split('class="sp"').length - 1, 5);
  assert.ok(!out.includes('<dl'));
  assert.ok(out.includes('멸종위기 야생생물 Ⅰ급'));
  assert.ok(!out.includes('표시 설정을 확인하지 못해'));
});

test('설정이 손상되면(INVALID) 빈 객체 카드를 정상 카드처럼 그리지 않고 빈 상태를 알린다', async () => {
  storage.set('terre.mock.serviceSettings', '{손상');
  const cards = await cardsAs('corp@terre.dev');
  assert.ok(cards.length > 0 && cards.every(c => Object.keys(c).length === 0));
  const out = html(cards);
  assert.ok(!out.includes('class="sp"'), '카드 틀을 만들지 않는다');
  assert.ok(!out.includes('사진 없음') && !out.includes('멸종위기'), '빈 이름 · 빈 등급 문구가 없다');
  assert.ok(out.includes('종 정보 표시 설정을 확인하지 못해 보호종 카드를 보여 드릴 수 없습니다'));
});

test('일부만 빈 객체면 나머지만 그리고 숨긴 개수를 알린다. 값이 null · 빈 문자열이면 "데이터 없음"', () => {
  const out = html([
    { ktsn: 'syn1', koreanName: '합성종', grade: null, photoUrl: null, photoCredit: null, photoPage: null,
      displayFields: [{ key: 'koreanName', label: '국명', value: '합성종' }, { key: FAMILY, label: '과', value: null }, { key: 'x', label: '목', value: ' ' }] },
    {},
  ]);
  assert.deepEqual(infoRows(out), [['국명', '합성종'], ['과', '데이터 없음'], ['목', '데이터 없음']]);
  assert.ok(out.includes('표시 설정을 확인하지 못한 카드 1개는 보이지 않습니다.'));
  assert.ok(!firstCard(out).includes('멸종위기'), '등급이 없으면 카드에 빈 "멸종위기" 문구를 붙이지 않는다');
});

test('국명 없는 카드의 사진 대체문구 · 사진 출처도 대체 표제를 쓴다', () => {
  const out = html([{ grade: 'II', photoUrl: 'https://example.org/syn.jpg', photoCredit: '합성 저작자', photoPage: null, displayFields: [] }]);
  assert.ok(out.includes('alt="보호종 사진"'));
  assert.ok(out.includes('<li>보호종 사진: 합성 저작자</li>'));
  assert.ok(out.includes('멸종위기 야생생물 Ⅱ급'));
});
