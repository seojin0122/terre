// 실제 화면 컴포넌트(ISIC5 연계 #128)의 서버 렌더 결과를 검사한다. 클릭 · 브라우저 레이아웃 검사는 아니다. 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server;
let Preview;
let Current;
let History;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
  });
  ({ Preview, Current, History } = await server.ssrLoadModule('/src/pages/AdminIsic5Mappings.tsx'));
});

after(async () => { await server?.close(); });

const counts = { rowCount: 9, industryCount: 3, candidateCount: 4, autoMappedCount: 1, requiresActivityDetailCount: 1 };
const upload = (extra = {}) => ({
  valid: true, applied: false, versionId: null, label: '합성 라벨', fileSha256: 'a'.repeat(64), ...counts,
  errors: [], warnings: [],
  mappings: [
    { code: '90001', name: '합성 단일', edition: 'ISIC Rev.5', status: 'AUTO_MAPPED', mappedCode: 'Z001', requiresActivityDetail: false, candidates: [{ code: 'Z001', title: 'Syn A' }] },
    { code: '90002', name: '합성 복수', edition: 'ISIC Rev.5', status: 'REQUIRES_ACTIVITY_DETAIL', mappedCode: null, requiresActivityDetail: true, candidates: [{ code: 'Z002', title: 'Syn B' }, { code: 'Z003', title: 'Syn C' }, { code: 'Z004', title: 'Syn D' }] },
    { code: '90003', name: '합성 없음', edition: 'ISIC Rev.5', status: 'UNMAPPED', mappedCode: null, requiresActivityDetail: false, candidates: [] },
  ],
  ...extra,
});
const version = (id, extra = {}) => ({
  id, label: `합성 버전 ${id}`, fileName: `synthetic-${id}.xlsx`, fileSha256: String(id).repeat(64).slice(0, 64),
  uploadedAt: '2000-01-01T00:00:00Z', active: false, sources: { ksic: '합성 KSIC / 2000-01-01', custom: '합성 기타' },
  ...counts, canActivate: true, ...extra,
});
const noop = () => {};
const preview = (result, busy = null) =>
  renderToStaticMarkup(createElement(Preview, { result, fileName: 'synthetic.xlsx', busy, onCancel: noop, onApply: noop }));
const buttons = html => [...html.matchAll(/<button([^>]*)>([^<]*)<\/button>/g)].map(m => ({ text: m[2], disabled: m[1].includes('disabled') }));
const btn = (html, text) => buttons(html).find(b => b.text === text);

test('미리보기는 "아직 적용 안 됨"이고 적용됨 표시가 없다. 수 · 지문 · 모든 후보를 보인다', () => {
  const html = preview(upload());
  assert.ok(html.includes('미리보기 · 아직 적용 안 됨'));
  assert.ok(!html.includes('적용 중'));
  assert.ok(html.includes('a'.repeat(64)));
  for (const c of ['Z001', 'Z002', 'Z003', 'Z004']) assert.ok(html.includes(`<b>${c}</b>`));
  assert.ok(html.includes('사업활동 확인 필요'));
  assert.ok(html.includes('<dd>9</dd>') && html.includes('<dd>4</dd>'));
  assert.equal(btn(html, '적용').disabled, false);
  // 복수 후보 하나를 고르는 입력이 없다
  assert.ok(!/<input|<select|type="radio"/.test(html));
});

test('검증 실패면 오류를 보이고 적용 버튼을 막는다', () => {
  const html = preview(upload({ valid: false, errors: ['행=3 열=C 종류=합성오류'] }));
  assert.ok(html.includes('검증 실패 · 적용할 수 없음'));
  assert.ok(html.includes('행=3 열=C 종류=합성오류'));
  assert.equal(btn(html, '적용').disabled, true);
});

test('적용 중에는 취소 · 적용을 모두 막고 처리 중 문구를 보인다', () => {
  const html = preview(upload(), { kind: 'apply' });
  assert.equal(btn(html, '적용 중…').disabled, true);
  assert.equal(btn(html, '취소').disabled, true);
});

const current = props => renderToStaticMarkup(createElement(Current, { onRetry: noop, ...props }));

test('현재 적용 중은 active 버전과 출처를 보이고, 없으면 빈 상태', () => {
  const html = current({ versions: [version(2, { active: true }), version(1)] });
  assert.ok(html.includes('합성 버전 2'));
  assert.ok(!html.includes('합성 버전 1'));
  assert.ok(html.includes('합성 KSIC / 2000-01-01'));
  assert.ok(html.includes('<dt>custom</dt>'), '모르는 출처 키는 이름 그대로 보인다');
  const none = current({ versions: [version(1)] });
  assert.ok(none.includes('아직 적용한 연계 자료가 없습니다.'));
});

test('이력을 다시 받는 중 · 받지 못했으면 현재 적용 상태를 단정하지 않는다', () => {
  const loading = current({ versions: undefined });
  assert.ok(loading.includes('현재 적용 상태를 확인하는 중…'));
  assert.ok(!loading.includes('적용 중</span>'));
  const failed = current({ versions: undefined, error: '버전 이력을 불러오지 못했습니다.' });
  assert.ok(failed.includes('현재 적용 상태를 확인하지 못했습니다.'));
  assert.ok(!failed.includes('적용 중</span>'));
  assert.ok(!failed.includes('바뀌지 않았습니다'));
  assert.equal(btn(failed, '다시 시도').disabled, false);
});

test('이력의 행마다 그 버전의 출처 · 지문을 읽기 전용으로 보이고, 복원 불가 이력도 볼 수 있다', () => {
  const list = [
    version(3, { active: true, sources: { ksic: 'CURRENT_SOURCE / 2000-03-01' } }),
    version(2, { sources: { ksic: 'HISTORICAL_SOURCE / 2000-02-01' } }),
    version(1, { canActivate: false, sources: { ksic: 'LEGACY_SOURCE / 2000-01-01' } }),
    version(4, { canActivate: false, sources: {} }),
  ];
  const html = renderToStaticMarkup(createElement(History, { versions: list, busy: null, onActivate: noop }));
  const details = [...html.matchAll(/<details[^>]*>([\s\S]*?)<\/details>/g)].map(m => m[1]);
  assert.equal(details.length, 4);
  assert.ok(details[0].includes('CURRENT_SOURCE / 2000-03-01') && details[0].includes(list[0].fileSha256));
  assert.ok(details[1].includes('HISTORICAL_SOURCE / 2000-02-01') && !details[1].includes('CURRENT_SOURCE'));
  assert.ok(details[2].includes('LEGACY_SOURCE / 2000-01-01') && !details[2].includes('CURRENT_SOURCE'));
  assert.ok(details[3].includes('기록된 출처가 없습니다.'));
  // 펼치기 안에는 활성화 버튼 같은 조작이 없다
  for (const d of details) assert.ok(!d.includes('<button'));
});

test('이력: 적용 중 · 활성화 · 복원 불가를 나누고, 처리 중이면 활성화 버튼을 막는다', () => {
  const list = [version(3, { active: true }), version(2), version(1, { canActivate: false })];
  const html = renderToStaticMarkup(createElement(History, { versions: list, busy: null, onActivate: noop }));
  assert.equal(buttons(html).filter(b => b.text === '활성화').length, 1);
  assert.ok(html.includes('복원 불가'));
  assert.ok(html.includes('적용 중'));
  const busy = renderToStaticMarkup(createElement(History, { versions: list, busy: { kind: 'activate', id: 2 }, onActivate: noop }));
  assert.equal(btn(busy, '활성화 중…').disabled, true);
});
