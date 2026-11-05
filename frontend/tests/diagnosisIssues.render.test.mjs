// 실제 화면 컴포넌트의 서버 렌더 결과를 검사한다. HTTP 계약 검증이나 브라우저 레이아웃 검사는 아니다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server;
let DiagnosisIssues;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
  });
  ({ DiagnosisIssues } = await server.ssrLoadModule('/src/pages/DiagnosisIssues.tsx'));
});

after(async () => { await server?.close(); });

const row = (name, extra = {}) => ({ name, code: name, locked: false, group: 'FIRST', pressureLevel: 'H',
  verification: 'PREDICTED', noLocation: false, evidence: ['합성 압력 근거', '합성 위치 근거'], ...extra });
const render = (issues, props = {}) => renderToStaticMarkup(createElement(DiagnosisIssues, { issues, ...props }));
const badges = html => [...html.matchAll(/<span class="dg-confidence[^\"]*">([^<]*)<\/span>/g)].map(match => match[1]);
const names = html => [...html.matchAll(/<h4>([^<]*)<\/h4>/g)].map(match => match[1]);
const headings = html => [...html.matchAll(/<h3>([^<]*) <span>/g)].map(match => match[1]);

test('완성본의 네 표시 그룹 순서를 유지하고 해당 없음·새 그룹을 표시하지 않는다', () => {
  const html = render([
    row('미확인', { group: 'NEW_GROUP' }), row('무관', { group: 'NOT_RELEVANT' }),
    row('산정 불가 항목', { group: 'INCALCULABLE' }), row('참고 항목', { group: 'REFERENCE' }),
    row('확인 항목', { group: 'CHECK' }), row('우선 항목'),
  ]);
  assert.deepEqual(headings(html), ['우선 확인', '확인', '참고', '산정 불가']);
  assert.deepEqual(names(html), ['우선 항목', '확인 항목', '참고 항목', '산정 불가 항목']);
  assert.equal((html.match(/<span>1건<\/span>/g) ?? []).length, 4);
  assert.ok(!html.includes('해당 없음'));
  assert.ok(!html.includes('분류 정보 없음'));
});

test('이슈가 3건을 넘어도 모든 이름·근거·신뢰도가 표시된다', () => {
  const issues = Array.from({ length: 7 }, (_, i) => row(`이슈 ${i}`, { evidence: [`근거 ${i}`] }));
  const html = render(issues);
  assert.equal(names(html).length, 7);
  assert.equal(badges(html).length, 7);
  for (let i = 0; i < 7; i++) assert.ok(html.includes(`근거 ${i}`));
  assert.ok(html.includes('<span>7건</span>'));
  assert.ok(!html.includes('권한이 없습니다'));
  assert.ok(!html.includes('상담 문의'));
  assert.ok(!html.includes('세부 내용 잠김'));
});

test('완성본처럼 누락·null 신뢰도는 Potential이고 명시된 Verified는 유지한다', () => {
  const html = render([
    row('검증', { verification: 'VERIFIED' }), row('잠재'),
    row('누락', { verification: undefined }), row('null', { verification: null }), row('새 값', { verification: 'HIGH' }),
  ]);
  assert.deepEqual(badges(html), ['Verified', 'Potential', 'Potential', 'Potential', '신뢰도 정보 없음']);
});

test('완성본처럼 위치 미반영 true만 배지로 표시하고 근거는 evidence에서 표시한다', () => {
  const missing = render([row('미반영', { noLocation: true, evidence: ['관측 자료가 없습니다.'] })]);
  assert.ok(missing.includes('위치 미반영'));
  assert.ok(missing.includes('관측 자료가 없습니다.'));
  assert.ok(!missing.includes('위치 반영 여부 정보 없음'));
  const known = render([row('반영', { noLocation: false })]);
  assert.ok(!known.includes('위치 미반영'));
  assert.ok(!known.includes('위치 반영 여부 정보 없음'));
  for (const noLocation of [null, undefined, 'false']) {
    const unknown = render([row('불명', { noLocation })]);
    assert.ok(!unknown.includes('위치 반영 여부 정보 없음'));
    assert.ok(!unknown.includes('위치 미반영'));
  }
});

test('위치 근거는 evidence만 표시하며 locationNote를 중복 표시하거나 대체 근거로 쓰지 않는다', () => {
  const html = render([row('위치 근거', { locationNote: '화면 밖 위치 메모', evidence: ['반경 내 관측 기록'] })]);
  assert.ok(html.includes('반경 내 관측 기록'));
  assert.ok(!html.includes('화면 밖 위치 메모'));
  const noteOnly = render([row('근거 없음', { locationNote: '화면 밖 위치 메모', evidence: [] })]);
  assert.ok(!noteOnly.includes('화면 밖 위치 메모'));
  assert.ok(!noteOnly.includes('연결 압력 · 위치 근거'));
});

test('결과 누락·null·잘못된 응답을 이슈 0건으로 표시하지 않는다', () => {
  for (const issues of [undefined, null, {}, '[]']) {
    const html = render(issues);
    assert.ok(html.includes('이 진단의 이슈 결과를 확인할 수 없습니다.'));
    assert.ok(!html.includes('이 진단에서 확인할 이슈가 없습니다.'));
    assert.equal(names(html).length, 0);
  }
  const empty = render([]);
  assert.ok(empty.includes('이 진단에서 확인할 이슈가 없습니다.'));
  assert.ok(!empty.includes('이 진단의 이슈 결과를 확인할 수 없습니다.'));
});

test('잠금 항목에 상세 값이 섞여 와도 이름·근거·신뢰도·위치 메모를 DOM에 노출하지 않는다', () => {
  const html = render([row('비공개이름', { locked: true, verification: 'VERIFIED',
    evidence: ['비공개근거'], locationNote: '비공개위치', pressureLevelLabel: '비공개수준' })]);
  assert.ok(html.includes('세부 내용 잠김'));
  assert.ok(html.includes('이 이슈의 상세 내용은 무료 열람 범위에 포함되지 않습니다.'));
  assert.ok(html.includes('aria-hidden="true"'));
  assert.ok(html.includes('<button type="button" class="mini primary">상담 문의</button>'));
  assert.ok(!html.includes('권한이 없습니다'));
  for (const secret of ['비공개이름', '비공개근거', '비공개위치', '비공개수준']) assert.ok(!html.includes(secret));
  assert.equal(badges(html).length, 0);
  assert.equal(names(html).length, 0);
});

test('유효한 항목은 유지하면서 손상 항목을 안내하며 전체 손상도 빈 결과로 바꾸지 않는다', () => {
  for (const input of [[null, 42, { group: 'FIRST' }], [row('정상'), null]]) {
    const html = render(input);
    assert.ok(html.includes('일부 이슈 정보를 표시하지 못했습니다.'));
    assert.ok(html.includes('role="status"'));
    assert.ok(!html.includes('이 진단에서 확인할 이슈가 없습니다.'));
  }
  assert.deepEqual(names(render([row('정상'), null])), ['정상']);
});

test('이름·압력 라벨·근거의 HTML은 실행 요소가 아니라 텍스트로 출력한다', () => {
  const html = render([row('<script>alert(1)</script>', {
    pressureLevelLabel: '<img src=x onerror=alert(1)>', evidence: ['<b>원문</b> & 설명'],
  })]);
  assert.ok(html.includes('&lt;script&gt;alert(1)&lt;/script&gt;'));
  assert.ok(html.includes('&lt;img src=x onerror=alert(1)&gt;'));
  assert.ok(html.includes('&lt;b&gt;원문&lt;/b&gt; &amp; 설명'));
  assert.ok(!html.includes('<script>'));
  assert.ok(!html.includes('<img'));
});

test('같은 그룹 내 순서는 rank·product·압력 수준과 무관하게 응답 순서를 유지한다', () => {
  const html = render([
    row('먼저 받은 낮음', { pressureLevel: 'L', rank: 9, product: 1 }),
    row('나중 받은 높음', { pressureLevel: 'VH', rank: 1, product: 25 }),
  ]);
  assert.deepEqual(names(html), ['먼저 받은 낮음', '나중 받은 높음']);
});

test('ND·NA는 낮음과 구분하고 알 수 없는 수준을 낮음으로 바꾸지 않는다', () => {
  const html = render([
    row('데이터 없음', { pressureLevel: 'ND' }), row('연관 없음', { pressureLevel: 'NA' }),
    row('불명', { pressureLevel: 'NEW_LEVEL', pressureLevelLabel: '낮음', evidence: [] }),
  ]);
  const pressureBadges = [...html.matchAll(/<b class="lvb ([^"]+)">([^<]*)<\/b>/g)].map(([, tone, label]) => ({ tone, label }));
  assert.deepEqual(pressureBadges, [
    { tone: 'nd', label: '데이터 없음' },
    { tone: 'na', label: '연관 없음' },
    { tone: 'nd', label: '수준 정보 없음' },
  ]);
  const noDetails = render([row('근거 없는 열린 이슈', { evidence: [], pressureLevel: null })]);
  assert.ok(!noDetails.includes('연결 압력 · 위치 근거'));
  assert.ok(!noDetails.includes('무료 열람 범위'));
});

test('완성본의 그룹 없는 과거 응답은 잠기지 않은 이슈 이름만 표시한다', () => {
  const html = render([row('예전 이슈 A', { group: null }), row('예전 이슈 B', { group: undefined }),
    row('숨겨야 할 과거 이름', { group: null, locked: true })]);
  assert.deepEqual(headings(html), []);
  assert.deepEqual(badges(html), []);
  assert.ok(html.includes('예전 이슈 A'));
  assert.ok(html.includes('예전 이슈 B'));
  assert.ok(!html.includes('숨겨야 할 과거 이름'));
  assert.ok(!html.includes('합성 압력 근거'));
});

test('해당 없음뿐인 결과는 빈 이슈 안내만 보이고 잠금·문의는 표시하지 않는다', () => {
  const html = render([row('표시 제외', { group: 'NOT_RELEVANT' }),
    row('표시 제외 잠금', { group: 'NOT_RELEVANT', locked: true })]);
  assert.ok(html.includes('이 진단에서 확인할 이슈가 없습니다.'));
  assert.ok(!html.includes('표시 제외'));
  assert.ok(!html.includes('상담 문의'));
});

test('상세 제한 응답은 완성본처럼 비어 있는 근거를 미제공이 아닌 제한으로 안내한다', () => {
  const issues = [row('열린 이름', { evidence: [] })];
  const html = render(issues, { detailLocked: true });
  assert.ok(html.includes('열린 이름'));
  assert.ok(html.includes('이슈의 근거와 신뢰도 세부는 무료 열람 범위에 포함되지 않습니다.'));
  assert.ok(html.includes('상담 문의'));
  assert.ok(!render(issues).includes('무료 열람 범위'));
  assert.ok(!render([], { detailLocked: true }).includes('상담 문의'));
});
