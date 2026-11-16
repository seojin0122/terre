// 실제 작업 목록 컴포넌트·상태를 hook/HTTP/시간 대역으로 실행한다. 실제 저장소 검사는 DocAnalysisNotificationsIntegrationTest가 맡는다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createContext, runInContext } from 'node:vm';
import ts from 'typescript';
import { notificationBusy, watchedJobs } from '../src/renewal/lib/jobNotifications.ts';

const source = ts.createSourceFile('JobsDock.tsx', readFileSync(new URL('../src/renewal/components/JobsDock.tsx', import.meta.url), 'utf8'), ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
const names = ['JobsProvider', 'JobsButton', 'JobsToast', 'ratio', 'RECENT_MS', 'HIDDEN_KEY', 'hiddenIds', 'hide'];
const declarations = source.statements.filter(node => ts.isFunctionDeclaration(node) ? names.includes(node.name?.text)
  : ts.isVariableStatement(node) && node.declarationList.declarations.some(d => names.includes(d.name.getText(source))));
assert.equal(declarations.length, names.length);
const product = ts.transpileModule(declarations.map(node => node.getText(source)).join('\n'), {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.React, jsxFactory: 'h', jsxFragmentFactory: 'Fragment' },
}).outputText;
const h = (type, props, ...children) => ({ type, props: { ...props, children: children.flat() } });
const nodes = tree => Array.isArray(tree) ? tree.flatMap(nodes) : !tree || typeof tree !== 'object' ? [] : [tree, ...nodes(tree.props?.children)];
const text = tree => Array.isArray(tree) ? tree.map(text).join(' ') : tree && typeof tree === 'object' ? text(tree.props?.children) : tree == null || typeof tree === 'boolean' ? '' : String(tree);
const deferred = () => { let resolve, reject; const promise = new Promise((yes, no) => { resolve = yes; reject = no; }); return { promise, resolve, reject }; };
const settle = async () => { for (let i = 0; i < 8; i++) await Promise.resolve(); };
const done = id => ({ id, title: `합성 문서 ${id}`, siteName: '합성 사업장', status: 'SUCCEEDED', ocrPending: 0, imageOnly: 0, seen: false,
  framework: 'TNFD', pageCount: 2, pagesDone: 2, candidates: 1, needCheck: 0, pagesFailed: 0, finishedAt: new Date().toISOString() });

function harness(extra = {}) {
  const slots = [], effects = [], timers = [], failures = [], navigations = [];
  let cursor, dirty;
  const equal = (a, b) => a && b && a.length === b.length && a.every((v, i) => Object.is(v, b[i]));
  const ui = { modalOpen: false, fail: error => failures.push(error) };
  const context = createContext({ exports: {}, h, Fragment: 'fragment', Ctx: { Provider: 'provider' }, Date, Set, Promise,
    notificationBusy, watchedJobs, working: status => status === 'QUEUED' || status === 'RUNNING',
    parseTs: value => Date.parse(value), STATUS_TEXT: { SUCCEEDED: '분석 완료' }, IMAGE_STATUS_TEXT: {}, Icon: 'Icon',
    useUI: () => ui, useNavigate: () => to => navigations.push(to), useLocation: () => ({ pathname: '/home' }),
    sessionStorage: { getItem: () => null, setItem() {} }, document: { addEventListener() {}, removeEventListener() {} },
    setTimeout: callback => { timers.push(callback); return timers.length; }, clearTimeout() {}, setInterval: () => 1, clearInterval() {},
    useRef(initial) { const index = cursor++; return slots[index] ??= { current: initial }; },
    useState(initial) { const index = cursor++; if (!(index in slots)) slots[index] = typeof initial === 'function' ? initial() : initial;
      return [slots[index], update => { const next = typeof update === 'function' ? update(slots[index]) : update; if (!Object.is(next, slots[index])) { slots[index] = next; dirty = true; } }]; },
    useEffect(callback, deps) { const index = cursor++, before = slots[index]; slots[index] = { callback, deps, cleanup: before?.cleanup };
      if (!equal(before?.deps, deps)) effects.push(slots[index]); },
    useCallback(callback, deps) { const index = cursor++, before = slots[index]; if (!before || !equal(before.deps, deps)) slots[index] = { value: callback, deps }; return slots[index].value; },
    useMemo(callback, deps) { const index = cursor++, before = slots[index]; if (!before || !equal(before.deps, deps)) slots[index] = { value: callback(), deps }; return slots[index].value; },
    ...extra,
  });
  const components = runInContext(`${product}\n({JobsProvider,JobsButton,JobsToast});`, context);
  const render = (name, props = {}) => { for (let i = 0; i < 20; i++) { cursor = 0; dirty = false; const tree = components[name](props);
    for (const effect of effects.splice(0)) { effect.cleanup?.(); effect.cleanup = effect.callback(); }
    if (!dirty) return tree; } throw new Error('작업 알림 상태가 안정화되지 않았다'); };
  return { render, timers, failures, navigations, unmount: () => slots.forEach(slot => slot?.cleanup?.()) };
}

test('완료 판단은 AI 상태뿐 아니라 OCR·원문 대조까지 확인하고 지켜본 번호도 현재 목록으로 제한한다', () => {
  assert.equal(notificationBusy(done(1)), false);
  for (const patch of [{ status: 'QUEUED' }, { status: 'RUNNING' }, { ocrPending: 1 }, { imageOnly: 1 }]) assert.equal(notificationBusy({ ...done(1), ...patch }), true);
  const watched = watchedJobs(new Set([1, 2, 900]), [done(1), { ...done(3), imageOnly: 1 }, done(4)]);
  assert.deepEqual([...watched], [1, 3]);
  assert.equal(watchedJobs(watched, []).size, 0);
});

test('완료 알림 개별 정리는 서버 읽음 처리 뒤 목록에서만 없애며 진행 중 작업은 남긴다', async () => {
  let list = [done(1), { ...done(2), status: 'RUNNING' }, { ...done(3), ocrPending: 1 }];
  const seen = [];
  const run = harness({ docai: { active: async () => list, seen: async id => { seen.push(id); list = list.filter(job => job.id !== id); }, clearNotifications: async () => { throw Error('잘못된 전체 요청'); } } });
  const render = () => run.render('JobsProvider', { enabled: true }).props.value;
  render(); await settle(); let state = render();
  assert.equal(await state.dismiss(2), false); assert.equal(await state.dismiss(3), false); assert.deepEqual(seen, []);
  assert.equal(await state.dismiss(1), true); await settle(); state = render();
  assert.deepEqual(seen, [1]); assert.deepEqual(Array.from(state.jobs, job => job.id), [2, 3]);
  assert.deepEqual([...state.watched], [2, 3]); run.unmount();
});

test('완료 목록 비우기는 OCR 대기와 새 진행 작업을 보존하고 정리 전 느린 조회가 끝난 알림을 되살리지 않는다', async () => {
  const stale = deferred(), clearing = deferred(); let calls = 0;
  let list = [done(1), { ...done(2), imageOnly: 1 }, { ...done(3), status: 'RUNNING' }];
  const run = harness({ docai: { active: () => ++calls === 2 ? stale.promise : Promise.resolve(list),
    clearNotifications: async () => { await clearing.promise; list = list.filter(notificationBusy); return { cleared: 15 }; }, seen: async () => {} } });
  const render = () => run.render('JobsProvider', { enabled: true }).props.value;
  render(); await settle(); let state = render();
  const oldPoll = state.refresh(); const action = state.clear();
  assert.equal(render().changing, true);
  clearing.resolve(); assert.equal(await action, true); await settle();
  stale.resolve([done(1)]); await oldPoll; await settle(); state = render();
  assert.deepEqual(Array.from(state.jobs, job => job.id), [2, 3]); assert.equal(state.changing, false);
  assert.deepEqual([...state.watched], [2, 3]); run.unmount();
});

test('알림 정리 실패는 목록과 원래 이력을 그대로 두고 오류를 알리며 중복 정리를 보내지 않는다', async () => {
  const pending = deferred(); let calls = 0; const list = [done(1)];
  const run = harness({ docai: { active: async () => list, seen: async () => { calls++; await pending.promise; }, clearNotifications: async () => { throw Error('중복 요청'); } } });
  const render = () => run.render('JobsProvider', { enabled: true }).props.value;
  render(); await settle(); const state = render(), action = state.dismiss(1);
  assert.equal(await state.clear(), false); assert.equal(await state.dismiss(1), false);
  pending.reject(Error('합성 통신 실패')); assert.equal(await action, false); await settle();
  assert.equal(calls, 1); assert.equal(run.failures.length, 1); assert.deepEqual(Array.from(render().jobs, job => job.id), [1]); run.unmount();
});

test('화면을 떠난 뒤 늦은 조회·정리 응답은 다른 접속의 목록을 수정하지 않는다', async () => {
  const pending = deferred(); const run = harness({ docai: { active: () => pending.promise } });
  run.render('JobsProvider', { enabled: true }); run.unmount(); pending.resolve([done(1)]); await settle();
  const tree = run.render('JobsProvider', { enabled: false }); assert.equal(tree.props.value.jobs.length, 0); assert.equal(run.failures.length, 0);
});

test('정리 중 목록을 껐다 다시 켜면 단추가 풀리고 이전 응답은 새 정리를 끝내거나 덮지 않는다', async () => {
  const oldAction = deferred(), nextAction = deferred(); let list = [done(1)], seenCalls = 0, clearCalls = 0;
  const run = harness({ docai: { active: async () => list, seen: async () => { seenCalls++; await oldAction.promise; },
    clearNotifications: async () => { clearCalls++; await nextAction.promise; list = []; return { cleared: 1 }; } } });
  const render = enabled => run.render('JobsProvider', { enabled }).props.value;
  render(true); await settle(); const first = render(true).dismiss(1);
  assert.equal(render(true).changing, true);
  render(false); let state = render(true); await settle(); state = render(true);
  assert.equal(state.changing, false, '이전 접속의 요청 대기 표시가 남지 않는다');
  const second = state.clear(); assert.equal(render(true).changing, true);
  oldAction.resolve(); assert.equal(await first, false); assert.equal(render(true).changing, true, '이전 응답이 새 요청의 잠금을 풀지 않는다');
  nextAction.resolve(); assert.equal(await second, true); await settle(); state = render(true);
  assert.equal(state.changing, false); assert.equal(state.jobs.length, 0); assert.equal(seenCalls, 1); assert.equal(clearCalls, 1); run.unmount();
});

test('작업 목록의 보기는 완료 알림만 정리하고 진행 중 보기에는 읽음 요청을 보내지 않는다', async () => {
  const list = [done(1), { ...done(2), ocrPending: 1 }], removed = [], cleared = [];
  const run = harness({ useJobs: () => ({ jobs: list, watched: new Set(), changing: false, dismiss: async id => removed.push(id), clear: async () => cleared.push(true) }) });
  let tree = run.render('JobsButton'); nodes(tree).find(node => node.props?.className?.startsWith('jobs-btn')).props.onClick(); tree = run.render('JobsButton');
  const buttons = nodes(tree).filter(node => node.type === 'button');
  const views = buttons.filter(node => text(node).trim() === '보기');
  assert.equal(buttons.filter(node => text(node) === '지우기').length, 1, 'OCR 대기 행에는 지우기 단추가 없다');
  await views[0].props.onClick(); await views[1].props.onClick();
  assert.deepEqual(removed, [1]); assert.deepEqual(run.navigations, ['/analyses/1', '/analyses/2']);
  await buttons.find(node => text(node) === '완료 목록 비우기').props.onClick(); assert.deepEqual(cleared, [true]);
  assert.match(text(tree), /문서와 분석 이력은 남습니다/); run.unmount();
});

test('글자 대조 중에는 완료 토스트가 없고 완료 결과 보기는 같은 알림 정리 절차를 쓴다', async () => {
  let jobs = [{ ...done(1), imageOnly: 1 }]; const removed = [];
  const run = harness({ useJobs: () => ({ jobs, watched: new Set([1]), changing: false, dismiss: async id => removed.push(id) }) });
  assert.equal(run.render('JobsToast'), null); jobs = [done(1)]; const tree = run.render('JobsToast');
  const view = nodes(tree).find(node => node.type === 'button' && text(node) === '결과 보기');
  assert.ok(view); await view.props.onClick(); assert.deepEqual(removed, [1]); assert.deepEqual(run.navigations, ['/analyses/1']); run.unmount();
});
