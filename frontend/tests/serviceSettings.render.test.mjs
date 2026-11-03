// 실제 화면 컴포넌트(관리자 서비스 설정 #98)의 서버 렌더 결과를 검사한다. 클릭 · 브라우저 레이아웃 검사는 아니다. 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server;
let ServiceSettingsForm;
let formOf;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
  });
  ({ ServiceSettingsForm } = await server.ssrLoadModule('/src/pages/AdminServiceSettings.tsx'));
  ({ formOf } = await server.ssrLoadModule('/src/lib/serviceSettings.ts'));
});

after(async () => { await server?.close(); });

const noop = () => {};
const BASE = ['ktsn', 'koreanName', 'scientificName', 'taxonGroup'];
const SETTINGS = {
  paywallEnabled: false, freeIssueGroups: ['FIRST'], freeIssueLimit: 3,
  speciesFieldsByRole: { CORP: BASE, CONSULTANT: BASE, ADMIN: BASE },
  availableSpeciesFields: [
    { key: 'ktsn', label: '종 번호' }, { key: 'koreanName', label: '국명' }, { key: 'scientificName', label: '학명' },
    { key: 'taxonGroup', label: '분류군' }, { key: 'source.00000000000000000a01', label: '합성 원본 열' },
  ],
  status: 'AVAILABLE',
};
const render = (props = {}) => {
  const settings = props.settings ?? SETTINGS;
  return renderToStaticMarkup(createElement(ServiceSettingsForm, {
    settings, form: formOf(settings), tried: false, busy: false, onChange: noop, onSubmit: noop, onDiscard: noop, ...props,
  }));
};
const buttons = html => [...html.matchAll(/<button([^>]*)>([^<]*)<\/button>/g)].map(m => ({ text: m[2], disabled: m[1].includes('disabled') }));
const checked = (html, value) => [...html.matchAll(/<input([^>]*)>/g)].map(m => m[1])
  .filter(a => a.includes(`value="${value}"`)).map(a => a.includes('checked'));

test('기본값: 제한 꺼짐(전체 무료) 안내 · 그룹과 건수는 보관값으로 보이고, 바뀐 내용이 없으면 저장 · 변경 취소를 막는다', () => {
  const html = render();
  assert.ok(html.includes('모든 기업이 진단 · 추천 · 보고서의 이슈를 전부 봅니다'));
  assert.ok(html.includes('제한을 꺼 두어도 아래 그룹 · 건수는 함께 저장되고'));
  assert.ok(html.includes('지도의 보호종 카드는 이 설정으로 잠기지 않습니다'));
  assert.deepEqual(checked(html, 'FIRST'), [true]);
  assert.deepEqual(checked(html, 'ALL'), [false]);
  assert.ok(html.includes('value="3"'));
  assert.ok(html.includes('바뀐 내용이 없습니다.'));
  for (const b of buttons(html).filter(b => ['저장', '변경 취소'].includes(b.text))) assert.equal(b.disabled, true, b.text);
});

test('역할 세 개마다 고를 수 있는 항목을 모두 보이고, 기본 4개가 켜져 있으면 "기본 4개로" 를 막는다', () => {
  const html = render();
  for (const role of ['기업 담당자', '컨설턴트', '시스템 관리자']) assert.ok(html.includes(`${role}에게 보일 항목`), role);
  assert.deepEqual(checked(html, 'ktsn'), [true, true, true]);
  assert.deepEqual(checked(html, 'source.00000000000000000a01'), [false, false, false]);
  assert.ok(html.includes('합성 원본 열'));
  assert.ok(buttons(html).filter(b => b.text === '기본 4개로').every(b => b.disabled));
});

test('한 역할에서 모두 끄면 분류 정보 숨김을 알리고, 바뀐 값이면 저장을 켠다', () => {
  const form = { ...formOf(SETTINGS), fields: { ...formOf(SETTINGS).fields, CONSULTANT: [] } };
  const html = render({ form });
  assert.ok(html.includes('선택 없음'));
  assert.ok(html.includes('이 역할의 종 카드에 분류 정보가 보이지 않습니다'));
  assert.equal(buttons(html).find(b => b.text === '저장').disabled, false);
  assert.equal(buttons(html).filter(b => b.text === '기본 4개로' && !b.disabled).length, 1);
});

test('저장을 눌렀으면 그룹 없음 · 건수 오류를 칸 아래에 보인다', () => {
  const form = { ...formOf(SETTINGS), groups: [], limit: '1001' };
  const html = render({ form, tried: true });
  assert.ok(html.includes('이슈 그룹을 하나 이상 골라 주세요.'));
  assert.ok(html.includes('이슈 수는 0 ~ 1,000 사이의 정수로 입력해 주세요.'));
  assert.ok(html.includes('aria-invalid="true"'));
});

test('서버가 INVALID 를 주면 제한될 수 있다고 경고한다(어느 설정이 틀렸는지 단정하지 않는다)', () => {
  const settings = { ...SETTINGS, paywallEnabled: true, freeIssueGroups: [], freeIssueLimit: 0,
    speciesFieldsByRole: { CORP: [], CONSULTANT: [], ADMIN: [] }, status: 'INVALID' };
  const html = render({ settings });
  assert.ok(html.includes('role="alert"'));
  assert.ok(html.includes('종 카드 표시나 무료 기업의 이슈 열람이 제한될 수 있습니다'));
  assert.ok(html.includes('나머지 이슈는 잠금으로 보입니다'), '제한 켜짐 안내');
});

test('정상 무료 정책 + 종 설정만 INVALID 인 조합에서도 "이슈가 닫혀 있다"고 단정하지 않는다(리뷰 N1)', () => {
  const settings = { ...SETTINGS, speciesFieldsByRole: { CORP: [], CONSULTANT: BASE, ADMIN: BASE }, status: 'INVALID' };
  const html = render({ settings });
  assert.ok(html.includes('제한될 수 있습니다'));
  assert.ok(!html.includes('닫혀 있습니다'));
  assert.ok(html.includes('모든 기업이 진단 · 추천 · 보고서의 이슈를 전부 봅니다'), '무료 정책은 받은 값(전체 무료) 그대로 보인다');
});

test('저장 중에는 모든 입력과 버튼을 막는다', () => {
  const form = { ...formOf(SETTINGS), limit: '4' };
  const html = render({ form, busy: true });
  assert.ok(html.includes('저장 중…'));
  assert.ok([...html.matchAll(/<input([^>]*)>/g)].every(m => m[1].includes('disabled')));
  assert.ok(buttons(html).every(b => b.disabled));
});
