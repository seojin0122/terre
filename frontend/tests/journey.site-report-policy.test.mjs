// 실제 화면 함수와 useLoad를 실행한다. React hook·JSX·HTTP·지도는 합성 대역이며 DOM/실서버 검사는 아니다.
// Vite나 디스크 모듈 캐시를 만들지 않아 다른 journey 테스트와 캐시를 공유하지 않는다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createContext, runInContext } from 'node:vm';
import ts from 'typescript';
import { ApiError } from '../src/lib/httpError.ts';

function executable(path, names) {
  const source = ts.createSourceFile(path, readFileSync(new URL(path, import.meta.url), 'utf8'), ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
  const declarations = source.statements.filter(node => (ts.isFunctionDeclaration(node) && names.includes(node.name?.text))
    || (ts.isVariableStatement(node) && node.declarationList.declarations.some(d => names.includes(d.name.getText(source)))));
  assert.equal(declarations.length, names.length, '제품의 실제 함수·상수를 모두 실행해야 한다');
  return ts.transpileModule(declarations.map(node => node.getText(source)).join('\n'), {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.React },
  }).outputText;
}
const siteCode = executable('../src/renewal/analysis/panels/LocateView.tsx', ['SiteView']);
const reportCode = executable('../src/renewal/pages/Report.tsx', ['STATES', 'STATUSES', 'FLOW_KEYS', 'positiveId', 'reportScopeOf', 'evidenceOwner', 'clearFlow', 'reportUrl', 'byDisclosure', 'ReportContent', 'ExportButtons', 'ExportHistory', 'IndicatorItem', 'DisclosureGroup']);
const loadCode = executable('../src/renewal/lib/useLoad.ts', ['useLoad']);
const coverageCode = executable('../src/renewal/pages/Diagnosis.tsx', ['CoverageBars']);
// 요청 hook과 실제 대응률 화면을 연결하는 시험 어댑터. 캐시·오류 처리 규칙은 제품 함수를 그대로 실행한다.
const coverageProbeCode = `function CoverageProbe() {
  const result = useLoad(() => api.get('/reports/coverage'), []);
  captureCoverage(result);
  return React.createElement('section', null,
    React.createElement('button', { onClick: result.reload }, '다시 확인'),
    CoverageBars({ title: '합성 기업 대응률', rows: result.data, error: result.error, errorCode: result.errorCode }));
}`;
const nodes = tree => Array.isArray(tree) ? tree.flatMap(nodes) : !tree || typeof tree !== 'object' ? [] : [tree, ...nodes(tree.props?.children)];
const text = tree => Array.isArray(tree) ? tree.map(text).join(' ') : tree == null || typeof tree === 'boolean' ? '' : typeof tree === 'object' ? text(tree.props?.children) : String(tree);
const same = (a, b) => a && b && a.length === b.length && a.every((x, i) => Object.is(x, b[i]));
const site = { id: 7, orgId: 10, name: '합성 사업장', regionName: '합성 지역', lat: 36, lng: 127 };
const corp = { id: 1, role: 'CORP', frameworks: ['TNFD'], org: { id: 10, name: '합성 기업', plan: 'PRO' } };
const consultant = { ...corp, role: 'CONSULTANT' };
const scope = count => ({ type: 'ORGANIZATION', siteCount: count });
const row = { indicatorId: 81, code: 'GOV-A', name: '기업 공통 근거', disclosureCode: 'GOV', state: 'CORP_INPUT', status: 'OPEN', rule: 'corp', inputType: 'text', siteScoped: false, fulfilled: false, evidence: [], sites: [] };
const summary = count => ({ scope: scope(count), indicators: [row], total: 1, fulfilled: 0, pct: 0,
  counts: { SECURED: 0, OBTAINABLE: 0, CORP_INPUT: 1 }, leap: { basis: '합성 자료', stages: [] } });

function harness(name, props = {}, { me = corp, params = '', app = {}, get, post, del } = {}) {
  const h = { slots: [], cursor: 0, effects: [], dirty: true, tree: null, requests: [], failures: [], toasts: [], modal: null,
    params: new URLSearchParams(params), me, app, refreshed: 0 };
  const slot = initial => { const index = h.cursor++; if (!(index in h.slots)) h.slots[index] = initial(); return { index, value: h.slots[index] }; };
  const jsx = (type, value, key) => ({ type, props: value ?? {}, key });
  h.ui = { openModal(value) { h.modal = value; }, toast(value) { h.toasts.push(value); }, fail(error) { h.failures.push(error); } };
  h.api = Object.fromEntries(['get', 'post', 'del', 'download'].map(method => [method, async (path, body) => {
    h.requests.push({ method, path, body });
    return ({ get, post, del }[method])?.(path, body);
  }]));
  const context = createContext({
    exports: {}, React: { Fragment: 'fragment', createElement: (type, props, ...children) => jsx(type, { ...props,
      ...(children.length ? { children: children.length === 1 ? children[0] : children } : {}) }, props?.key) },
    ApiError, URLSearchParams, Number, JSON, Promise, setTimeout, PRIVATE_EVIDENCE: 'REPORT_PRIVATE_EVIDENCE',
    useState(initial) { const { index, value } = slot(() => typeof initial === 'function' ? initial() : initial); return [value, update => {
      const next = typeof update === 'function' ? update(h.slots[index]) : update;
      if (!Object.is(next, h.slots[index])) { h.slots[index] = next; h.dirty = true; }
    }]; },
    useRef(initial) { return slot(() => ({ current: initial })).value; },
    useId() { return slot(() => `synthetic-${h.cursor}`).value; },
    useEffect(fn, deps) { const { value } = slot(() => ({ deps: undefined, cleanup: null }));
      if (!same(value.deps, deps)) { value.deps = deps; h.effects.push(() => { value.cleanup?.(); value.cleanup = fn(); }); }
    },
    useCallback(fn, deps) { const { value } = slot(() => ({})); if (!same(value.deps, deps)) { value.deps = deps; value.fn = fn; } return value.fn; },
    useAuth: () => ({ me: h.me, setMe() {} }), useUI: () => h.ui, api: h.api,
    captureCoverage: value => { h.coverage = value; },
    useMapView: () => ({ ...h.app, me: h.me, ui: h.ui }),
    useSearchParams: () => [h.params, update => { h.params = typeof update === 'function' ? update(h.params) : update; h.dirty = true; }],
    isSingleSiteRegion: () => false, byFw: () => 0, fwShort: value => value, canContinueJourney: () => true,
    displayDateTime: value => value, infoHint: () => ({}), journeyUrl: path => path,
    EV_CSS: {}, EV_NAME: {}, EV_SOURCE: {}, EXPLAIN_NAME: {}, STATUS_CSS: {}, STATUS_NAME: {}, INPUT_NAME: {},
    ...Object.fromEntries(['Link', 'ConfirmModal', 'EditSiteModal', 'Icon', 'Judgement', 'Species', 'RadiusTable', 'Src', 'RegionFacts',
      'PageHead', 'AssessmentFreshnessNote', 'DocumentEntry', 'Loading', 'Empty', 'EvidenceBoard', 'Hero', 'Term', 'LockNote',
      'ConflictNotice', 'CrosswalkView', 'FrameworksModal', 'PlanModal', 'Spinner', 'LockIcon', 'DownloadIcon', 'EvidenceLine',
      'ExplanationBox', 'InputModal', 'DocPickerModal', 'ExplainModal', 'MaterialHint'].map(value => [value, value])),
  });
  const component = runInContext(`${loadCode}\n${siteCode}\n${reportCode}\n${coverageCode}\n${coverageProbeCode}\n${name};`, context);
  h.render = () => {
    for (let i = 0; i < 30; i++) {
      h.cursor = 0; h.dirty = false; h.tree = component(props);
      for (const effect of h.effects.splice(0)) effect();
      if (!h.dirty) return h.tree;
    }
    throw new Error('합성 hook 상태가 안정화되지 않았다');
  };
  h.settle = async () => { for (let i = 0; i < 20; i++) { await Promise.resolve(); if (h.dirty) h.render(); } };
  h.update = values => { Object.assign(props, values); h.render(); };
  h.unmount = () => h.slots.forEach(value => value?.cleanup?.());
  h.find = predicate => { const value = nodes(h.tree).find(predicate); assert.ok(value, '해당 화면 요소가 있어야 한다'); return value; };
  h.button = label => h.find(node => node.type === 'button' && text(node).trim().startsWith(label));
  h.render();
  return h;
}
const exportProps = count => ({ fw: 'TNFD', orgQ: '', scopeSiteId: null, locked: false, ready: true, scope: scope(count), onNoSites() {} });
const downloads = h => nodes(h.tree).filter(node => node.type === 'button' && node.props.className === 'dl');

test('사업장 수정·삭제는 기업 담당자가 상세를 받은 뒤 사업장명 바로 아래에서 항상 본다', () => {
  const h = harness('SiteView', {}, { app: { site, detail: site, species: [] } });
  const header = h.find(node => node.props.className === 'card-head');
  const headingIndex = header.props.children.findIndex(node => node?.type === 'h1');
  assert.equal(header.props.children[headingIndex + 1].props['aria-label'], '사업장 관리');
  assert.deepEqual(nodes(header).filter(node => node.type === 'button').map(text).slice(1), ['수정', '삭제']);
  assert.ok(!nodes(h.tree).filter(node => node.type === 'details').some(node => nodes(node).some(child => child.type === 'button' && ['수정', '삭제'].includes(text(child)))));
  h.button('수정').props.onClick();
  assert.equal(h.modal.type, 'EditSiteModal'); assert.equal(h.modal.props.s, site);
  for (const options of [{ me: consultant, app: { site, detail: site, species: [] } }, { app: { site, detail: null, species: [] } }]) {
    const hidden = harness('SiteView', {}, options);
    assert.ok(!nodes(hidden.tree).some(node => node.props['aria-label'] === '사업장 관리'));
  }
});

test('합성 사업장 삭제 성공은 선택 해제·목록 재조회, 실패는 선택과 기존 목록을 보존한다', async () => {
  for (const fails of [false, true]) {
    const actions = [], error = new ApiError(409, '등록된 문서가 있습니다.', 'SITE_HAS_DOCUMENTS');
    const h = harness('SiteView', {}, { app: { site, detail: site, species: [], chooseSite: id => actions.push(['choose', id]), reloadSites: async () => actions.push(['reload']) },
      del: async path => { assert.equal(path, '/sites/7'); if (fails) throw error; } });
    h.button('삭제').props.onClick();
    assert.match(h.modal.props.body, /기존에 내보낸 보고서는 유지/); assert.match(h.modal.props.body, /문서가 있으면 삭제할 수 없/);
    assert.doesNotMatch(h.modal.props.body, /진단 기록.*함께 삭제/);
    assert.equal(h.requests.length, 0, '확인 전에는 삭제하지 않는다');
    await h.modal.props.onOk();
    if (fails) { assert.deepEqual(actions, []); assert.equal(h.failures[0], error); assert.equal(h.toasts.length, 0); }
    else { assert.deepEqual(actions, [['choose', null], ['reload']]); assert.equal(h.failures.length, 0); assert.equal(h.toasts.length, 1); }
  }
});

test('사업장 0곳이면 두 형식 모두 차단하고 권한에 맞는 등록 안내만 보인다', async () => {
  for (const me of [corp, consultant]) {
    const h = harness('ExportButtons', exportProps(0), { me });
    assert.ok(downloads(h).every(node => node.props.disabled));
    assert.match(text(h.tree), /등록된 사업장이 없어 새 보고서를 만들 수 없습니다/);
    const links = nodes(h.tree).filter(node => node.type === 'Link');
    if (me.role === 'CORP') assert.equal(links[0].props.to, '/map');
    else { assert.equal(links.length, 0); assert.match(text(h.tree), /기업 담당자에게 사업장 등록을 요청/); }
    for (const button of downloads(h)) { assert.ok(button.props['aria-describedby']); await button.props.onClick(); }
    assert.equal(h.requests.length, 0); h.unmount();
  }
});

test('조회 중·실패를 사업장 없음으로 안내하지 않고 새 1곳 응답은 두 버튼을 해제한다', () => {
  const h = harness('ExportButtons', { ...exportProps(0), scope: null, ready: false });
  assert.ok(downloads(h).every(node => node.props.disabled));
  assert.doesNotMatch(text(h.tree), /등록된 사업장이 없어/);
  h.update({ scope: scope(1), ready: true });
  assert.ok(downloads(h).every(node => !node.props.disabled)); h.unmount();
});

test('화면이 오래돼 서버가 409를 돌려줘도 친절한 안내 후 새 조회 결과로 해제한다', async () => {
  const props = exportProps(1); let refreshes = 0;
  props.onNoSites = () => refreshes++;
  const h = harness('ExportButtons', props, { post: async () => { throw new ApiError(409, '사업장이 없습니다.', 'REPORT_EXPORT_NO_SITE'); } });
  await downloads(h)[0].props.onClick(); h.render();
  assert.equal(refreshes, 1); assert.ok(downloads(h).every(node => node.props.disabled));
  assert.match(text(h.tree), /등록된 사업장이 없어/); assert.equal(h.failures.length, 0);
  h.update({ scope: scope(0) }); assert.ok(downloads(h).every(node => node.props.disabled));
  h.update({ scope: scope(1) }); assert.ok(downloads(h).every(node => !node.props.disabled));
  assert.doesNotMatch(text(h.tree), /등록된 사업장이 없어/); h.unmount();
});

test('사업장이 있으면 PDF·Excel은 원래 기업/사업장 범위로 생성하고 다운로드한다', async () => {
  for (const [format, siteId, orgQ] of [['PDF', null, ''], ['XLSX', 7, 'orgId=10']]) {
    const h = harness('ExportButtons', { ...exportProps(1), scopeSiteId: siteId, orgQ }, {
      post: async () => ({ id: 30 }), get: async () => ({ status: 'DONE' }),
    });
    await downloads(h)[format === 'PDF' ? 0 : 1].props.onClick();
    assert.equal(h.requests[0].path, `/reports/exports${orgQ ? '?' + orgQ : ''}`);
    assert.deepEqual(JSON.parse(JSON.stringify(h.requests[0].body)), { framework: 'TNFD', format, ...(siteId ? { scopeSiteId: siteId } : {}) });
    assert.ok(h.requests.some(request => request.method === 'download' && request.path === '/reports/exports/30/file'));
    h.unmount();
  }
});

test('다른 409와 유료 제한은 기존 오류·요금제 안내로 처리한다', async () => {
  for (const error of [new ApiError(409, '다른 충돌', 'OTHER_CONFLICT'), new ApiError(402, '유료')]) {
    const h = harness('ExportButtons', exportProps(1), { post: async () => { throw error; } });
    await downloads(h)[0].props.onClick(); h.render();
    if (error.status === 402) assert.equal(h.modal.type, 'PlanModal'); else assert.equal(h.failures[0], error);
    assert.ok(downloads(h).every(node => !node.props.disabled)); h.unmount();
  }
});

test('화면의 실제 summary 범위를 내보내기에 전달하고 기업 공통 근거 조회·편집을 유지한다', async () => {
  const report = summary(0);
  const h = harness('ReportContent', {}, { get: async path => path === '/frameworks' ? [{ code: 'TNFD', indicator_count: 1 }]
    : path.startsWith('/reports/summary') ? report : [] });
  await h.settle();
  const exports = h.find(node => node.type?.name === 'ExportButtons');
  assert.equal(exports.props.scope, report.scope); assert.equal(exports.props.ready, true);
  const indicator = h.find(node => node.type?.name === 'IndicatorItem');
  assert.equal(indicator.props.canInput, true); assert.equal(indicator.props.x, row);
  const before = h.requests.length;
  exports.props.onNoSites(); h.render(); await h.settle();
  assert.ok(h.requests.slice(before).some(request => request.path.startsWith('/reports/summary')));
  assert.ok(h.requests.slice(before).some(request => request.path === '/sites')); h.unmount();
});

test('사업장 없는 기업의 공통 근거 입력은 실제 항목 화면에서 계속 열린다', () => {
  const h = harness('IndicatorItem', { x: row, fw: 'TNFD', fwCode: 'TNFD', scopeSiteId: null, siteView: false,
    canInput: true, canExplain: true, orgQ: '', onSaved() {}, preparing: true, focusReady: false });
  h.button('근거 입력').props.onClick();
  assert.equal(h.modal.type, 'InputModal'); assert.equal(h.modal.props.row, row); assert.equal(h.modal.props.site, undefined);
  h.unmount();
});

test('summary 조회 실패는 실제 보고서 화면에서도 0곳 범위를 만들지 않는다', async () => {
  const h = harness('ReportContent', {}, { get: async path => {
    if (path === '/frameworks') return [{ code: 'TNFD', indicator_count: 1 }];
    if (path.startsWith('/reports/summary')) throw new ApiError(503, '합성 조회 실패');
    return [];
  } });
  await h.settle();
  const exports = h.find(node => node.type?.name === 'ExportButtons');
  assert.equal(exports.props.scope, null); assert.equal(exports.props.ready, false); h.unmount();
});

test('비공개 문서 근거로 막힌 보고서는 실패·다시 불러오기가 아니라 열람 제한 이유로 보인다', async () => {
  const reason = '이 계정으로 열람할 수 없는 비공개 문서 근거가 포함되어 있어 보고서를 표시하지 않습니다.';
  const h = harness('ReportContent', {}, { me: consultant, params: 'org=10', get: async path => {
    if (path === '/frameworks') return [{ code: 'TNFD', indicator_count: 1 }];
    if (path.startsWith('/projects/customers')) return [{ orgId: 10, name: '합성 기업' }];
    if (path.startsWith('/reports/summary')) throw new ApiError(403, reason, 'REPORT_PRIVATE_EVIDENCE');
    return [];
  } });
  await h.settle();
  const empty = h.find(node => node.type === 'Empty' && node.props.desc === reason);
  assert.equal(empty.props.title, '이 계정으로는 보고서를 볼 수 없습니다');
  assert.equal(empty.props.action, undefined, '권한 제한은 다시 불러와도 같으므로 다시 불러오기를 두지 않는다');
  h.unmount();
});

for (const [status, code, message] of [
  [403, 'REPORT_PRIVATE_EVIDENCE', '이 계정으로 열람할 수 없는 비공개 문서 근거가 포함되어 있습니다.'],
  [503, 'SERVICE_UNAVAILABLE', '잠시 후 다시 확인해 주세요.'],
]) {
  test(`대응률 성공 후 동일 범위 재조회가 ${status}이면 캐시 숫자를 숨기고 재성공 시 새 값으로 돌아온다`, async () => {
    const previous = [{ framework: 'TNFD', name: 'TNFD', pct: 77, fulfilled: 77, total: 100 }];
    const next = [{ framework: 'TNFD', name: 'TNFD', pct: 25, fulfilled: 1, total: 4 }];
    let response = previous;
    const h = harness('CoverageProbe', {}, { get: async () => {
      if (response instanceof Error) throw response;
      return response;
    } });
    try {
      await h.settle();
      assert.match(text(h.tree), /77\s*%/);
      assert.match(text(h.tree), /77\s*\/\s*100/);
      response = new ApiError(status, message, code);
      h.button('다시 확인').props.onClick(); h.render(); await h.settle();
      assert.equal(h.coverage.data, previous, '실제 hook이 같은 범위의 이전 data를 보존한 상태여야 한다');
      assert.equal(h.coverage.errorCode, code);
      assert.doesNotMatch(text(h.tree), /77\s*%|77\s*\/\s*100/);
      const notice = h.find(node => node.props.role === 'status');
      assert.ok(text(notice).includes(message));
      if (status === 403) assert.doesNotMatch(text(notice), /대응률을 불러오지 못했습니다/);
      else assert.match(text(notice), /대응률을 불러오지 못했습니다/);
      response = next;
      h.button('다시 확인').props.onClick(); h.render(); await h.settle();
      assert.equal(h.coverage.error, null);
      assert.match(text(h.tree), /25\s*%/);
      assert.match(text(h.tree), /1\s*\/\s*4/);
      assert.ok(!text(h.tree).includes(message));
    } finally { h.unmount(); }
  });
}

test('대응률 재조회가 정상 빈 목록이면 이전 숫자와 오류 안내, 임의의 0%를 표시하지 않는다', async () => {
  let response = [{ framework: 'TNFD', pct: 77, fulfilled: 77, total: 100 }];
  const h = harness('CoverageProbe', {}, { get: async () => response });
  try {
    await h.settle(); assert.match(text(h.tree), /77\s*%/);
    response = [];
    h.button('다시 확인').props.onClick(); h.render(); await h.settle();
    assert.equal(h.coverage.data, response);
    assert.equal(h.coverage.error, null);
    assert.doesNotMatch(text(h.tree), /77\s*%|77\s*\/\s*100|0\s*%|대응률을 불러오지 못했습니다/);
    assert.ok(!nodes(h.tree).some(node => node.props.role === 'status'));
  } finally { h.unmount(); }
});

test('근거항목이 하나인 공시 항목은 한 줄로 합치고, 여러 개인 항목은 묶음으로 둔다', async () => {
  const one = { ...row, indicatorId: 91, name: '이사회 감독 체계 설명', disclosureCode: 'Governance A', disclosureName: '이사회 감독', disclosureNameOrig: 'Board oversight' };
  const a = { ...row, indicatorId: 92, name: '영향 식별 결과', disclosureCode: 'Strategy A', disclosureName: '식별한 의존·영향' };
  const b = { ...a, indicatorId: 93, name: '의존도 식별 결과' };
  const h = harness('ReportContent', {}, { get: async path => {
    if (path === '/frameworks') return [{ code: 'TNFD', indicator_count: 3 }];
    if (path.startsWith('/reports/summary')) return { ...summary(1), indicators: [one, a, b], total: 3 };
    return [];
  } });
  await h.settle();
  const items = nodes(h.tree).filter(n => n.type?.name === 'IndicatorItem');
  const kicker = items.find(n => n.props.x.indicatorId === 91).props.kicker;
  assert.deepEqual([kicker?.code, kicker?.name, kicker?.orig], ['Governance A', '이사회 감독', 'Board oversight'],
    '하나뿐인 항목은 묶음 머리 없이 그 줄 안에 공시 번호 · 이름을 적는다');
  assert.equal(nodes(h.tree).filter(n => n.props?.className === 'disc single').length, 1);
  const group = h.find(n => n.type?.name === 'DisclosureGroup');
  assert.equal(group.props.g.code, 'Strategy A');
  assert.deepEqual(Array.from(group.props.g.items, x => x.indicatorId), [92, 93]);
  assert.equal(group.props.focus, false);
  assert.ok(items.filter(n => n.props.x.disclosureCode === 'Strategy A').every(n => !n.props.kicker), '묶음 안의 줄에는 공시 번호를 다시 적지 않는다');
  h.unmount();
});

test('여러 항목 묶음은 처음에 펼쳐 있고 접을 수 있으며, 고른 근거가 있으면 접힌 채로 두지 않는다', async () => {
  const g = { code: 'Strategy A', name: '식별한 의존·영향', orig: null, items: [{ ...row, indicatorId: 92, fulfilled: true }, { ...row, indicatorId: 93 }] };
  const h = harness('DisclosureGroup', { g, focus: false, children: '줄' });
  await h.settle();
  const head = () => h.find(node => node.type === 'button' && node.props.className === 'disc-h');
  assert.equal(head().props['aria-expanded'], true);
  assert.match(text(head()), /1\s*\/\s*2/);
  head().props.onClick(); h.render();
  assert.equal(head().props['aria-expanded'], false);
  assert.equal(nodes(h.tree).some(node => node.props?.className === 'ind-table'), false);
  h.update({ focus: true });
  assert.equal(head().props['aria-expanded'], true);
  assert.ok(nodes(h.tree).some(node => node.props?.className === 'ind-table'));
  h.unmount();
});

test('사업장이 없어도 이미 내보낸 보고서의 다운로드는 유지한다', async () => {
  const h = harness('ExportHistory', { orgQ: '' }, { get: async () => [{ id: 30, framework: 'TNFD', format: 'PDF', status: 'DONE', createdAt: '2026-11-11', scopeType: 'ORGANIZATION' }] });
  await h.settle(); await h.button('내려받기').props.onClick();
  assert.ok(h.requests.some(request => request.method === 'download' && request.path === '/reports/exports/30/file')); h.unmount();
});
