import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';
let server, ActionGroupCard, PreparationGuide, ActionInquiry;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom' });
  ({ ActionGroupCard } = await server.ssrLoadModule('/src/pages/Action.tsx'));
  ({ PreparationGuide } = await server.ssrLoadModule('/src/components/PreparationGuide.tsx'));
  ({ ActionInquiry } = await server.ssrLoadModule('/src/components/ActionInquiry.tsx'));
});
after(async () => { await server?.close(); });
const render = (component, props) => renderToStaticMarkup(createElement(component, props));
const group = { code: 'group', name: '합성 활동 그룹', issueCode: 'water', issueName: '물 이용', issueGroup: 'FIRST',
  steps: ['회피', '복원'], effect: '높음', difficulty: '낮음',
  // API에 부가 금액 필드가 들어와도 렌더하지 않는다.
  price: 990000, activities: [{ code: 'A', name: '합성 활동', mitigationStep: '회피', effect: '높음', difficulty: '낮음',
    ecosystem: '육상', description: '활동 설명', execAvailable: null, price: 880000 }] };
const row = (id, extra = {}) => ({ indicatorId: id, name: `준비 자료 ${id}`, disclosureCode: 'A-1', state: 'CORP_INPUT',
  rule: 'corp', guide: '기업 목표와 계획을 준비합니다.', hint: null, inputType: 'text', supplyChannel: null, mvpScope: 'MVP',
  status: 'OPEN', siteScoped: false, sites: [], ...extra });

test('실제 활동 카드에 완화 위계·난이도·효과·선택·문의가 보이고 금액은 노출하지 않는다', () => {
  const html = render(ActionGroupCard, { group, selected: 'A', onChoose() {}, onInquiry() {} });
  for (const text of ['물 이용', '우선 확인', '완화 위계: 회피', '난이도: 낮음', '기대효과: 높음', '활동 설명', '선택됨', '이 활동으로 문의하기']) assert.ok(html.includes(text), text);
  assert.ok(!html.includes('990000')); assert.ok(!html.includes('880000'));
  assert.ok(html.includes('aria-pressed="true"'));
});

test('컨설턴트 카드에는 문의가 없고 선택은 유지한다', () => {
  const html = render(ActionGroupCard, { group, onChoose() {} });
  assert.ok(!html.includes('이 활동으로 문의하기'));
  assert.ok(html.includes('이 활동 검토'));
});

test('공시 준비는 MVP·미충족/불명 상태를 먼저 표시하며 활동 선택과 충족을 구분한다', () => {
  const report = { framework: 'TNFD', indicators: [row(1), row(2, { status: 'FULFILLED' }), row(3, { mvpScope: 'Phase2' }),
    row(4, { siteScoped: true, sites: [], status: 'FULFILLED' })] };
  const html = render(PreparationGuide, { report, siteId: 7 });
  assert.ok(html.includes('활동을 골라도 근거는 따로 채워야 합니다.'));
  assert.ok(html.includes('준비 자료 1'));
  assert.ok(html.includes('준비 자료 4'));
  assert.ok(!html.includes('준비 자료 2'));
  assert.ok(!html.includes('준비 자료 3'));
  assert.ok(html.includes('상태 확인 필요'));
  assert.ok(html.includes('기업이 직접 입력'));
});

test('빈 준비 자료와 6개씩 더보기, 특수 문자를 안전하게 표시한다', () => {
  assert.ok(render(PreparationGuide, { report: { framework: 'CDSB', indicators: [] }, siteId: 7 }).includes('기본으로 준비할 항목이 없습니다'));
  const html = render(PreparationGuide, { report: { framework: 'TNFD', indicators: Array.from({ length: 8 }, (_, i) => row(i, { name: `<자료 ${i}>` })) }, siteId: 7 });
  assert.ok(html.includes('&lt;자료 0&gt;'));
  assert.ok(!html.includes('&lt;자료 6&gt;'));
  assert.ok(html.includes('2개 더 보기'));
});

test('문의 양식은 입력 제한·명시 동의·비금액 안내·일반 상담을 제공한다', () => {
  const html = render(ActionInquiry, { siteId: 7, groups: [], initialMessage: '일반 상담', contactName: '합성 담당자', email: 'qa@example.invalid', onClose() {} });
  for (const text of ['type="email"', 'maxLength="100"', 'maxLength="3000"', '개인정보 수집·이용', '문의 보내기', '일반 상담', '비용과 기간은 상담에서 안내']) assert.ok(html.includes(text), text);
  assert.ok(!html.includes('관심 활동'));
  assert.ok(!html.includes('checked=""'));
});
