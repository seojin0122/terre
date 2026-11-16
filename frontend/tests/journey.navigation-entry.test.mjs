// 실제 Home/CameraSync/MapProvider 상태/진단 진입 컴포넌트를 hook·라우터·지도·HTTP 대역으로 실행한다.
// 브라우저·실제 WebGL·배포 API 검증과는 별개이며 저장·진단 실행 API를 호출하지 않는다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createContext, runInContext } from 'node:vm';
import ts from 'typescript';
import { clearViewState, loadCamera, saveCamera } from '../src/renewal/lib/viewState.ts';
import { latestHistory, readDiagnosisEntry } from '../src/renewal/lib/diagnosisEntry.ts';
import { journeyUrl, clearJourney, isAssessmentCurrent, canContinueJourney, pastViewState } from '../src/renewal/lib/journey.ts';
import { customerSites } from '../src/renewal/lib/customerContext.ts';
import { nextRegionPick, isSingleSiteRegion, REGION_SELECT_LIMIT } from '../src/renewal/analysis/regionSelection.ts';
import { setAllProtectedLayers } from '../src/renewal/analysis/mapLayerState.ts';
import { notificationBusy } from '../src/renewal/lib/jobNotifications.ts';

function productFunctions(path, names) {
  const source = ts.createSourceFile(path, readFileSync(new URL(`../src/renewal/${path}`, import.meta.url), 'utf8'), ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
  const found = source.statements.filter(node => ts.isFunctionDeclaration(node) && names.includes(node.name?.text));
  assert.equal(found.length, names.length, '검사할 제품 함수가 모두 있어야 한다');
  return ts.transpileModule(found.map(node => node.getText(source)).join('\n'), {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.React, jsxFactory: 'h', jsxFragmentFactory: 'Fragment' },
  }).outputText;
}
const cameraCode = productFunctions('analysis/AnalysisPage.tsx', ['CameraSync']);
const sceneCode = productFunctions('analysis/scene.tsx', ['useMapState']);
const entryCode = productFunctions('components/DiagnosisEntry.tsx', ['DiagnosisEntryButton', 'DiagnosisChoiceModal']);
const homeCode = productFunctions('pages/Home.tsx', ['Home', 'StepContent', 'Kpi']);
const diagnosisCode = productFunctions('pages/Diagnosis.tsx', ['DiagnosisFor']);
const h = (type, props, ...children) => ({ type, props: { ...props, children: children.flat() } });
const flatten = node => Array.isArray(node) ? node.flatMap(flatten) : !node || typeof node !== 'object' ? [] : [node, ...flatten(node.props?.children)];
const depsEqual = (a, b) => !!a && !!b && a.length === b.length && a.every((value, index) => Object.is(value, b[index]));

function hooks(extra = {}) {
  const slots = [], effects = [];
  let cursor = 0, dirty = false;
  const context = createContext({ exports: {}, h, Fragment: 'fragment', URLSearchParams, Number, Date, Set,
    useRef(initial) { const index = cursor++; return slots[index] ??= { current: initial }; },
    useState(initial) {
      const index = cursor++;
      if (!(index in slots)) slots[index] = typeof initial === 'function' ? initial() : initial;
      return [slots[index], update => { const value = typeof update === 'function' ? update(slots[index]) : update; if (!Object.is(value, slots[index])) { slots[index] = value; dirty = true; } }];
    },
    useEffect(callback, deps) {
      const index = cursor++, before = slots[index];
      slots[index] = { callback, deps, cleanup: before?.cleanup };
      if (!depsEqual(before?.deps, deps)) effects.push(slots[index]);
    },
    useMemo(callback, deps) {
      const index = cursor++, before = slots[index];
      if (!before || !depsEqual(before.deps, deps)) slots[index] = { value: callback(), deps };
      return slots[index].value;
    },
    ...extra,
  });
  context.useCallback = (callback, deps) => context.useMemo(() => callback, deps);
  const render = (component, props) => {
    let tree;
    for (let i = 0; i < 20; i++) {
      cursor = 0; dirty = false; tree = component(props);
      for (const effect of effects.splice(0)) { effect.cleanup?.(); effect.cleanup = effect.callback(); }
      if (!dirty) return tree;
    }
    throw new Error('화면 상태가 안정되지 않았다');
  };
  return { context, render, unmount: () => slots.forEach(slot => slot?.cleanup?.()) };
}
const camera = { center: [127, 35], zoom: 11, pitch: 0, bearing: 0 };
const east = { id: 1, orgId: 10, name: '동부사업장', lat: 35, lng: 127 };
const north = { id: 2, orgId: 10, name: '북부사업장', lat: 36, lng: 128 };

function cameraHarness(focusSite) {
  const calls = [], navigations = [];
  const view = { me: { id: 91, role: 'CORP' }, site: null, sitesLoad: 'loading', takeExplicitPick: () => false,
    map: { restoreCamera: value => calls.push(['restore', value.center]), overview: () => calls.push(['overview']),
      flyToSite: site => calls.push(['site', site.id]), camera: () => camera, onMoveEnd: () => () => {} } };
  const location = { key: 'home-north', pathname: '/map', search: '?site=2&org=10', hash: '#summary', state: focusSite ? { focusSite, retained: '다른 화면 상태' } : null };
  const runner = hooks({ useMapView: () => view, useLocation: () => location,
    useNavigate: () => (url, options) => { navigations.push([url, options]); location.state = options.state; location.key = 'consumed-home-north'; },
    useSearchParams: () => [new URLSearchParams('site=2&org=10')], loadCamera, saveCamera, pad: () => ({}) });
  const component = runInContext(`${cameraCode}\nCameraSync;`, runner.context);
  return { view, calls, location, navigations, render: step => runner.render(component, { step }), unmount: runner.unmount };
}

test('홈에서 북부를 명시 선택하면 사업장 조회를 기다리고 동부 저장 위치 대신 북부로 맞춘다', () => {
  clearViewState(); saveCamera(91, null, 'map', { ...camera, siteId: east.id });
  const runner = cameraHarness(north.id);
  runner.render(0); assert.deepEqual(runner.calls, [], '조회 전 기억한 동부로 이동하지 않는다');
  runner.view.site = east; runner.render(0);
  assert.deepEqual(runner.calls, [], '조회 중 이전 사업장 참조가 남아도 명시한 북부가 확인되기 전에는 진입을 확정하지 않는다');
  runner.view.site = north; runner.view.sitesLoad = 'ok'; runner.render(0);
  assert.deepEqual(runner.calls, [['site', north.id]]);
  assert.equal(runner.navigations.length, 1);
  const [to, options] = runner.navigations[0];
  assert.deepEqual(JSON.parse(JSON.stringify(to)), { pathname: '/map', search: '?site=2&org=10', hash: '#summary' });
  assert.equal(options.replace, true); assert.equal(options.state.focusSite, undefined); assert.equal(options.state.retained, '다른 화면 상태');
  runner.render(0); assert.equal(runner.calls.length, 1, '다시 렌더돼도 명시 선택을 반복 적용하지 않는다');
  runner.unmount();
});

test('홈에서 맞춘 뒤 의도를 소비하므로 새로고침·뒤로 오기는 그 뒤 사용자가 옮긴 지도 위치를 복원한다', () => {
  clearViewState(); const first = cameraHarness(north.id); first.view.site = north; first.view.sitesLoad = 'ok'; first.render(0);
  assert.equal(first.location.state.focusSite, undefined);
  const moved = { ...camera, center: [130, 38], zoom: 8 };
  saveCamera(91, null, 'map', moved); first.unmount();
  for (const action of ['새로고침', '뒤로 오기']) {
    const returning = cameraHarness(first.location.state.focusSite); returning.view.site = north; returning.view.sitesLoad = 'ok'; returning.render(0);
    assert.deepEqual(returning.calls, [['restore', moved.center]], action); assert.equal(returning.navigations.length, 0, '소비한 의도로 다시 이동하지 않는다'); returning.unmount();
  }
});

test('일반 지도 메뉴 진입은 화면 위치를 기억하고 진단의 위치와 섞지 않는다', () => {
  clearViewState(); saveCamera(91, null, 'map', camera);
  saveCamera(91, null, 'diagnosis', { ...camera, center: [129, 37], siteId: north.id });
  const runner = cameraHarness(null); runner.view.site = north; runner.view.sitesLoad = 'ok';
  runner.render(0); assert.deepEqual(runner.calls[0], ['restore', camera.center]);
  runner.render(1); assert.deepEqual(runner.calls[1], ['restore', [129, 37]]);
  runner.unmount();
});

test('잘못된 명시 사업장이나 조회 실패를 다른 사업장으로 억지 맞춤하지 않는다', () => {
  clearViewState(); const runner = cameraHarness(999);
  runner.view.site = north; runner.view.sitesLoad = 'ok'; runner.render(0);
  assert.deepEqual(runner.calls, [['overview']]); runner.unmount();
  const failed = cameraHarness(north.id); failed.view.sitesLoad = 'failed'; failed.render(0);
  assert.deepEqual(failed.calls, [['overview']]); failed.unmount();
});

function mapStateHarness(map, probe = async () => true) {
  const ui = { toast() {}, fail() {} };
  const me = { id: 91, role: 'CORP' };
  const runner = hooks({
    useAuth: () => ({ me }), useUI: () => ui, useLeaveGuard: () => proceed => proceed(),
    useSearchParams: () => [new URLSearchParams(''), () => {}],
    useLoad: () => ({ loading: false, error: null, data: { revision: 'test', layers: [] }, reload() {} }),
    customerSites, getMeta: async () => ({ analysis: { radiiKm: [1, 5, 10] } }), setRadiiKm() {},
    api: { get: async path => path === '/sites' ? [] : {} }, setAllProtectedLayers,
    canLoadSatellite: probe, MAP_LAYER_TEXT: { satelliteFailed: '위성지도 조회 실패' },
    isSingleSiteRegion, nextRegionPick, REGION_SELECT_LIMIT, clearJourney, pad: () => ({}),
  });
  const component = runInContext(`${sceneCode}\nuseMapState;`, runner.context);
  let state;
  return { render() { state = runner.render(() => component(map)); return state; }, state: () => state, unmount: runner.unmount };
}
const reusedMap = () => ({ actualSatellite: true, setLayers(layers) { this.actualSatellite = layers.satellite; },
  setHandlers() {}, setRegistry() {}, setSites() {}, showBoundary() {} });

test('공유 지도를 다시 붙이면 새 버튼의 꺼짐 상태를 실제 위성 레이어에도 적용한다', async () => {
  const map = reusedMap(), first = mapStateHarness(map);
  const state = first.render(); assert.equal(state.layers.satellite, false); assert.equal(map.actualSatellite, false);
  await state.setSatellite(true); first.render(); assert.equal(map.actualSatellite, true);
  first.unmount();
  const second = mapStateHarness(map);
  assert.equal(second.render().layers.satellite, false); assert.equal(map.actualSatellite, false, '이전 화면의 위성 영상이 남지 않는다');
  second.unmount();
});

test('홈으로 나간 뒤 늦게 성공한 위성 확인은 재사용 지도와 새 버튼을 덮지 않는다', async () => {
  let resolve;
  const map = reusedMap(), first = mapStateHarness(map, () => new Promise(done => { resolve = done; }));
  const state = first.render(), enabling = state.setSatellite(true);
  first.unmount(); const second = mapStateHarness(map); second.render();
  resolve(true); await enabling; assert.equal(map.actualSatellite, false); second.unmount();
});

function entryHarness(rows, role = 'CORP') {
  const calls = [], routes = [], errors = [];
  let modal = null, resolve;
  const location = { key: 'entry', state: null };
  const ui = { openModal: value => { modal = value; }, closeModal: () => { modal = null; }, fail: error => errors.push(error) };
  const runner = hooks({
    useAuth: () => ({ me: { role } }), useLocation: () => location, useNavigate: () => (...args) => routes.push(args), useUI: () => ui,
    api: { get: path => { calls.push(path); return rows === 'pending' ? new Promise(done => { resolve = done; }) : rows instanceof Error ? Promise.reject(rows) : Promise.resolve(rows); } },
    latestHistory, journeyUrl, displayDateTime: x => x,
  });
  runInContext(entryCode, runner.context);
  const button = site => runner.render(runner.context.DiagnosisEntryButton, { site });
  return { button, calls, routes, errors, location, modal: () => modal, resolve: rows => resolve(rows), unmount: runner.unmount,
    choice() {
      const choiceRunner = hooks({ useUI: () => ui, useLocation: () => location, useNavigate: () => (...args) => routes.push(args), journeyUrl, displayDateTime: x => x });
      runInContext(entryCode, choiceRunner.context);
      return choiceRunner.render(choiceRunner.context.DiagnosisChoiceModal, modal.props);
    } };
}
const old = { id: 6, createdAt: '2026-11-10T00:00:00Z' };
const recent = { id: 7, createdAt: '2026-11-16T00:00:00Z' };

test('진단하기는 최신 이력을 조회해 선택 창을 열고 과거/새 진단을 서로 다른 의도로 이동한다', async () => {
  for (const mode of ['past', 'new']) {
    const runner = entryHarness([old, recent]); await runner.button(north).props.onClick();
    assert.deepEqual(runner.calls, ['/sites/2/assessments']); assert.equal(runner.routes.length, 0, '선택 전 진단이나 저장 요청이 없다');
    assert.equal(runner.modal().props.latest.id, recent.id);
    const choice = runner.choice(), buttons = flatten(choice).filter(node => node.type === 'button');
    assert.ok(flatten(choice).some(node => node.type === 'h3' && node.props.children.includes('최근에 진단한 이력이 있습니다. 해당 결과를 보여드릴까요?')));
    buttons[mode === 'past' ? 0 : 1].props.onClick();
    assert.equal(runner.routes[0][0], '/diagnosis?site=2&org=10');
    assert.equal(runner.routes[0][1].state.diagnosisEntry.mode, mode);
    assert.equal(runner.routes[0][1].state.diagnosisEntry.assessmentId, mode === 'past' ? recent.id : undefined);
    runner.unmount();
  }
});

test('이력 없음은 새 입력으로, 조회 실패는 오류로 구분하며 중복 클릭을 한 번만 요청한다', async () => {
  const empty = entryHarness([]); await empty.button(north).props.onClick();
  assert.equal(empty.modal(), null); assert.equal(empty.routes[0][1].state.diagnosisEntry.mode, 'new'); empty.unmount();
  const failure = entryHarness(new Error('조회 실패')); await failure.button(north).props.onClick();
  assert.equal(failure.errors.length, 1); assert.equal(failure.routes.length, 0); failure.unmount();
  const pending = entryHarness('pending'), button = pending.button(north);
  const first = button.props.onClick(), second = button.props.onClick();
  assert.equal(pending.calls.length, 1); pending.resolve([]); await Promise.all([first, second]); pending.unmount();
});

test('조회 중 다른 화면으로 떠나면 늦은 이력 응답이 이전 사업장의 창을 열지 않는다', async () => {
  const runner = entryHarness('pending'), request = runner.button(east).props.onClick();
  runner.unmount(); runner.resolve([recent]); await request;
  assert.equal(runner.modal(), null); assert.equal(runner.routes.length, 0);
});

test('읽기 전용 역할은 지난 결과만 열며 다른 화면으로 이동하면 선택 창을 닫는다', async () => {
  const runner = entryHarness([recent], 'CONSULTANT'); await runner.button(north).props.onClick();
  const choice = runner.choice(), buttons = flatten(choice).filter(node => node.type === 'button');
  assert.equal(buttons[1].props.disabled, true); buttons[1].props.onClick(); assert.equal(runner.routes.length, 0);
  runner.location.key = 'another-customer'; runner.choice(); assert.equal(runner.modal(), null); runner.unmount();
});

test('진단 진입 의도는 해당 사업장의 유효한 과거 번호와 새 입력만 허용한다', () => {
  assert.deepEqual(readDiagnosisEntry({ diagnosisEntry: { siteId: 2, mode: 'past', assessmentId: 7 } }, 2), { siteId: 2, mode: 'past', assessmentId: 7 });
  assert.equal(readDiagnosisEntry({ diagnosisEntry: { siteId: 1, mode: 'past', assessmentId: 7 } }, 2), null);
  assert.equal(readDiagnosisEntry({ diagnosisEntry: { siteId: 2, mode: 'past', assessmentId: -1 } }, 2), null);
  assert.equal(readDiagnosisEntry(null, 2), null);
  assert.deepEqual(readDiagnosisEntry({ diagnosisEntry: { siteId: 2, mode: 'new' } }, 2), { siteId: 2, mode: 'new' });
  assert.equal(latestHistory([recent, { ...recent, id: 9 }, old]).id, 9);
});

test('홈 사업장 카드는 명시적인 위치 의도를 주고, 홈 진단 단계도 공통 선택 절차를 쓴다', () => {
  let index = 0;
  const runner = hooks({ useAuth: () => ({ me: { name: '시험', org: { name: '합성기업' }, role: 'CORP', frameworks: ['TNFD'] } }),
    useJobs: () => ({ jobs: [] }), useLoad: () => [
      { data: [east, north] }, { data: [{ code: 'TNFD' }] }, { data: null },
    ][index++], fwShort: x => x, ROLE_NAME: { CORP: '기업 담당자' }, siteTone: () => 'none', siteLocText: () => '', siteIssueText: () => '',
    todayText: () => '오늘', dayText: () => '', journeyUrl, Link: 'link', Icon: 'icon', DiagnosisEntryButton: 'diagnosis-entry',
  });
  runInContext(homeCode, runner.context);
  const tree = runner.render(runner.context.Home), nodes = flatten(tree);
  const card = nodes.find(node => node.type === 'link' && node.props.className === 'home-site' && node.props.to.includes('site=2'));
  assert.equal(card.props.to, '/map?site=2&org=10'); assert.equal(card.props.state.focusSite, north.id);
  assert.equal(nodes.filter(node => node.type === 'diagnosis-entry').length, 1);
  const mapStep = nodes.find(node => node.type === 'link' && node.props.className === 'home-step' && node.props.to.startsWith('/map'));
  assert.equal(mapStep.props.state, undefined, '일반 지도 단계는 저장한 위치를 유지한다');
  runner.unmount();
});

function diagnosisHarness(mode, { pastError = null } = {}) {
  const calls = [], pastOpen = [];
  const latest = { id: 7, stale: false, actionSnapshotAvailable: true, createdAt: recent.createdAt, pressures: [], issues: [], tableVersions: {}, summary: { groupCounts: { PRIORITY: 1 } } };
  const previous = { ...latest, id: 6, createdAt: old.createdAt };
  let loadIndex = 0;
  const data = [north, latest, [old, recent], pastError ? null : previous, [], []];
  const runner = hooks({ useAuth: () => ({ me: { role: 'CORP' } }),
    useLocation: () => ({ state: { diagnosisEntry: { siteId: 2, mode, assessmentId: 6 } } }),
    useLeaveGuard: () => action => action(), useUI: () => ({}), useInPanel: () => true,
    useOutletContext: () => ({ setPastOpen: value => pastOpen.push(value) }),
    api: { get: path => { calls.push(['GET', path]); return Promise.resolve(null); }, post: path => { calls.push(['POST', path]); return Promise.resolve(null); } },
    useLoad: factory => { factory(); const index = loadIndex++; return { data: data[index], loading: false, error: index === 3 ? pastError : null, reload() {}, setData() {} }; },
    readDiagnosisEntry, pastViewState, isAssessmentCurrent, canContinueJourney, journeyUrl,
    displayDateTime: value => value, speciesEvidence: () => null, speciesInIssues: () => false,
    coreKm: () => 5, tableLabels: () => '저장 기준',
    ...Object.fromEntries(['PageHead', 'Loading', 'Spinner', 'Empty', 'ActivityCard', 'DiagHero', 'AssessmentFreshnessNote', 'ReferenceChangeNote', 'HexCard', 'IssueGroups',
      'IndustryBadges', 'PressureGroups', 'IndustryMappingInfo', 'Src', 'Term', 'LocationDetail', 'CoverageBars', 'Link', 'SiteMaterialNote', 'HistoryTable'].map(value => [value, value])),
  });
  const component = runInContext(`${diagnosisCode}\nDiagnosisFor;`, runner.context);
  return { tree: runner.render(component, { siteId: 2, picker: null, onChanged() {} }), calls, pastOpen, unmount: runner.unmount };
}

test('지난 분석 진입은 선택한 스냅샷만 읽고 입력 카드·활동 이동을 숨기며 새 진단을 실행하지 않는다', () => {
  const runner = diagnosisHarness('past'), nodes = flatten(runner.tree);
  assert.ok(runner.calls.some(([method, path]) => method === 'GET' && path === '/assessments/6'));
  assert.ok(runner.calls.every(([method]) => method === 'GET'));
  assert.equal(nodes.some(node => node.type === 'ActivityCard'), false);
  assert.equal(nodes.find(node => node.type === 'IssueGroups').props.issueAction, undefined);
  assert.equal(runner.pastOpen.at(-1), true);
  assert.equal(nodes.find(node => node.type === 'DiagHero').props.when, old.createdAt);
  runner.unmount();
  const failed = diagnosisHarness('past', { pastError: '합성 조회 실패' }), failedNodes = flatten(failed.tree);
  assert.equal(failedNodes.some(node => node.type === 'DiagHero'), false, '과거 조회가 실패해도 최신 결과로 대체하지 않는다');
  assert.equal(failedNodes.some(node => node.type === 'ActivityCard'), false);
  assert.ok(failedNodes.some(node => node.type === 'Empty' && node.props.title === '이전 진단을 불러오지 못했습니다'));
  failed.unmount();
});

test('새 분석 진입은 기존 입력 카드를 펼치며 실제 저장하고 진단 버튼을 누르기 전에는 진단 요청을 하지 않는다', () => {
  const runner = diagnosisHarness('new'), card = flatten(runner.tree).find(node => node.type === 'ActivityCard');
  assert.ok(card); assert.equal(card.props.editable, true); assert.equal(card.props.initiallyExpanded, true);
  assert.equal(card.props.s, north, '기존 사업장 입력값을 그대로 넘긴다');
  assert.ok(runner.calls.every(([method]) => method === 'GET'));
  assert.equal(runner.pastOpen.at(-1), false); runner.unmount();
});

test('홈 작업 요약도 OCR·원문 대조가 남은 실행을 분석 완료로 표시하지 않는다', () => {
  for (const patch of [{ ocrPending: 1 }, { imageOnly: 1 }]) {
    let index = 0;
    const runner = hooks({ useAuth: () => ({ me: { name: '시험', org: {}, role: 'CORP', frameworks: [] } }),
      useJobs: () => ({ jobs: [{ id: 1, title: '합성 문서', siteName: '합성 사업장', status: 'SUCCEEDED', pageCount: 1, pagesDone: 1, candidates: 1, seen: true, ocrPending: 0, imageOnly: 0, ...patch }] }),
      useLoad: () => [{ data: [] }, { data: [] }, { data: null }][index++], notificationBusy, working: value => value === 'RUNNING' || value === 'QUEUED',
      STATUS_TEXT: { SUCCEEDED: '분석 완료' }, todayText: () => '오늘', journeyUrl, Link: 'link', Icon: 'icon', ROLE_NAME: { CORP: '기업 담당자' },
    });
    runInContext(homeCode, runner.context); const tree = runner.render(runner.context.Home);
    const job = flatten(tree).find(node => node.props.className === 'home-job');
    assert.ok(job, '예전에 읽음 처리됐더라도 현재 대조 작업은 표시한다');
    const heading = flatten(job).find(node => node.type === 'b'); assert.deepEqual(heading.props.children, ['원문 대조 중']);
    runner.unmount();
  }
});
