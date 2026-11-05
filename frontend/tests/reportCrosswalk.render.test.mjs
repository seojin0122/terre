import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server, Table;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', logLevel: 'silent' });
  ({ ReportCrosswalkTable: Table } = await server.ssrLoadModule('/src/pages/ReportCrosswalk.tsx'));
});
after(async () => { await server?.close(); });
const target = { indicatorId: 2, framework: 'ESRS_E4', code: 'E1', name: '사업 대응', disclosureCode: 'E4-1', rule: 'corp', inputType: 'text', siteScoped: false, status: 'unmet' };
const source = { indicatorId: 1, framework: 'TNFD', code: 'T1', name: '기업 방침', disclosureCode: 'Strategy A', rule: 'corp', inputType: 'text', siteScoped: false, status: 'met', crosswalk: 'E4-1; ESRS 2 GOV-1', links: [target], unresolved: ['ESRS 2 GOV-1'], hasInput: true };
const render = (rows, extra = {}) => renderToStaticMarkup(createElement(Table, { rows, corp: true, onReuse: () => {}, ...extra }));

test('공식 대응 원문·실제 연결·미연결 항목과 기업 전체 상태를 구분해 표시한다', () => {
  const html = render([source]);
  for (const text of ['기업 방침', 'Strategy A', '사업 대응', 'E4-1', '충족', '미충족', '대조표의 대응:', '이 서비스에 근거항목 없음:', 'ESRS 2 GOV-1']) assert.ok(html.includes(text));
  assert.ok(html.includes('이어진 1개에 이 근거 넣기'));
});
test('미충족 기업 공통 입력 대상만 재사용하며 사업장별·자동·충족 대상을 제외한다', () => {
  const links = [target, { ...target, indicatorId: 3, siteScoped: true }, { ...target, indicatorId: 4, rule: 'diag' }, { ...target, indicatorId: 5, status: 'met' }];
  assert.ok(render([{ ...source, links }]).includes('이어진 1개에 이 근거 넣기'));
  for (const row of [{ ...source, hasInput: false }, { ...source, siteScoped: true }, { ...source, rule: 'diag' }]) assert.ok(!render([row]).includes('이 근거 넣기'));
  assert.ok(!render([source], { corp: false }).includes('이 근거 넣기'));
});
test('대응표가 비었거나 복사 중일 때 성공한 자료를 꾸미지 않는다', () => {
  assert.ok(render([]).includes('등록된 지표 대응표가 없습니다.'));
  const html = render([source], { busy: 1, message: '파일 소유 불일치' });
  assert.ok(html.includes('넣는 중…')); assert.ok(html.includes('disabled=""')); assert.ok(html.includes('파일 소유 불일치'));
});
