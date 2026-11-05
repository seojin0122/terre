// 실제 ReportContent의 공시 기준 저장 핸들러를 실행한다. hook/JSX/API 대역이며 실제 DOM 검사가 아니다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, Report, active;
const bridgeKey = Symbol.for('terre.test.report.lifecycle');
const previous = Object.getOwnPropertyDescriptor(globalThis, bridgeKey);
const requests = [];
let params, writes;
const slot = initial => {
  const owner = active, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = typeof initial === 'function' ? initial() : initial;
  return [owner, index];
};

before(async () => {
  Object.defineProperty(globalThis, bridgeKey, { configurable: true, value: {
    useState(initial) { const [owner, index] = slot(initial); return [owner.slots[index], value => { owner.slots[index] = typeof value === 'function' ? value(owner.slots[index]) : value; }]; },
    useRef(initial) { const [owner, index] = slot(() => ({ current: initial })); return owner.slots[index]; },
    useEffect(effect) { const [owner, index] = slot(null); if (owner.slots[index] == null) { owner.slots[index] = true; owner.effects.push(effect); } },
    useSearchParams() { return [params, update => { params = typeof update === 'function' ? update(params) : update; writes++; }]; },
    me: { id: 1, role: 'CORP', org: { id: 10, name: '합성 기업' } },
    useLoad(key) {
      const data = key.startsWith('frameworks:') ? { frameworks: [{ code: 'TNFD', name: 'TNFD' }, { code: 'GRI', name: 'GRI' }], all: false }
        : key.startsWith('report-sites:') ? [] : null;
      return { data, loading: false, retry() {} };
    },
    frameworks() { return new Promise(resolve => requests.push(resolve)); },
  } });
  const entry = '/src/pages/Report.tsx';
  const modules = {
    react: `const h=globalThis[Symbol.for('terre.test.report.lifecycle')];export const useState=(...a)=>h.useState(...a),useRef=(...a)=>h.useRef(...a),useEffect=(...a)=>h.useEffect(...a);`,
    'react-router': `export const Link=()=>null;export const useSearchParams=()=>globalThis[Symbol.for('terre.test.report.lifecycle')].useSearchParams();`,
    '../lib/auth': `export const useAuth=()=>({me:globalThis[Symbol.for('terre.test.report.lifecycle')].me});`,
    '../lib/useLoad': `export const useLoad=(key)=>globalThis[Symbol.for('terre.test.report.lifecycle')].useLoad(key);`,
    '../lib/api': `export const api={get:async()=>[]},referenceApi={frameworks:async()=>[]},reportApi={frameworks:()=>globalThis[Symbol.for('terre.test.report.lifecycle')].frameworks()};`,
    '../lib/journey': `export const clearJourney=p=>p,journeyUrl=()=>'/action';`,
    '../lib/reportJourney': `export const hasReportJourney=()=>false,loadReportJourney=async()=>null,positiveJourneyId=()=>null,reportEvidenceSelection=()=>null,reportJourneyQuery=()=>'';`,
    './usePageTitle': `export const usePageTitle=()=>{};`,
  };
  for (const [path, name] of [['../components/ConflictNotice','ConflictNotice'],['../components/LoadError','LoadError'],
    ['./ReportEvidenceList','ReportEvidenceList'],['./ReportItemAction','ReportItemAction'],['./ReportExport','ReportExport'],
    ['./ReportFrameworkPicker','FrameworkPickerModal'],['./ReportLeap','ReportLeap'],['./ReportReadiness','ReportReadiness'],
    ['./ReportCrosswalk','ReportCrosswalk']]) {
    modules[path] = `export function ${name}(){return null}`;
  }
  const jsx = '\0report-lifecycle-jsx';
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react', 'react-router'] },
    plugins: [{ name: 'report-lifecycle-fixture', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return jsx;
        if (importer?.replaceAll('\\', '/').endsWith(entry) && modules[id]) return '\0report-lifecycle:'+id;
      },
      load(id) {
        if (id === jsx) return `export const Fragment=Symbol.for('react.fragment');export const jsxDEV=(type,props,key)=>({type,props,key});export const jsx=jsxDEV,jsxs=jsxDEV;`;
        if (id.startsWith('\0report-lifecycle:')) return modules[id.slice('\0report-lifecycle:'.length)];
      },
    }],
  });
  ({ Report } = await server.ssrLoadModule(entry));
});
after(async () => { await server?.close(); if (previous) Object.defineProperty(globalThis, bridgeKey, previous); else delete globalThis[bridgeKey]; });

const nodes = node => Array.isArray(node) ? node.flatMap(nodes) : !node || typeof node !== 'object' || !node.props ? [] : [node, ...nodes(node.props.children)];
const text = node => Array.isArray(node) ? node.map(text).join('') : node == null || typeof node === 'boolean' ? '' : typeof node === 'object' ? text(node.props?.children) : String(node);
function harness() {
  requests.length = 0; params = new URLSearchParams('org=10&framework=TNFD'); writes = 0;
  const owner = { slots: [], cursor: 0, effects: [], cleanups: [] };
  const content = Report();
  let tree;
  const render = () => {
    active = owner; owner.cursor = 0;
    try { tree = content.type(content.props); } finally { active = null; }
    while (owner.effects.length) { const cleanup = owner.effects.shift()(); if (cleanup) owner.cleanups.push(cleanup); }
  };
  const find = predicate => { const node = nodes(tree).find(predicate); assert.ok(node); return node; };
  const saved = () => {
    // 탭이 하위 컴포넌트로 분리되어도 실제 제품 버튼의 핸들러를 실행한다.
    const tabs = find(n => typeof n.type === 'function' && n.type.name === 'FrameworkTabs');
    active = { slots: [], cursor: 0, effects: [] };
    let tabTree;
    try { tabTree = tabs.type(tabs.props); } finally { active = null; }
    const changeButton = nodes(tabTree).find(n => n.type === 'button' && text(n) === '공시 기준 바꾸기');
    assert.ok(changeButton);
    changeButton.props.onClick(); render();
    return find(n => typeof n.type === 'function' && n.type.name === 'FrameworkPickerModal').props.onSaved;
  };
  render();
  return { saved, unmount: () => owner.cleanups.forEach(fn => fn()), render };
}

test('고객 화면을 떠난 후 도착한 공시 기준 응답은 새 화면 주소를 바꾸지 않는다', async () => {
  const h = harness(), onSaved = h.saved();
  onSaved([{ code: 'TNFD', name: 'TNFD' }]);
  assert.equal(requests.length, 1);
  h.unmount(); params = new URLSearchParams('org=20&framework=TNFD'); writes = 0;
  requests[0]([{ code: 'GRI', name: '다른 이전 기준' }]);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(writes, 0); assert.equal(params.toString(), 'org=20&framework=TNFD');
  onSaved([{ code: 'GRI', name: '아주 늦은 저장 응답' }]);
  assert.equal(writes, 0); assert.equal(requests.length, 1);
});

test('같은 기업에서 연속 저장하면 이전 다시 조회 응답은 마지막 선택을 덮지 않는다', async () => {
  const h = harness(), onSaved = h.saved();
  onSaved([{ code: 'TNFD', name: 'TNFD' }]);
  onSaved([{ code: 'GRI', name: 'GRI' }]);
  assert.equal(requests.length, 2);
  requests[1]([{ code: 'GRI', name: 'GRI' }]); await new Promise(resolve => setImmediate(resolve));
  const saved = params.toString(); writes = 0;
  requests[0]([{ code: 'TNFD', name: 'TNFD' }]); await new Promise(resolve => setImmediate(resolve));
  assert.equal(params.toString(), saved); assert.equal(params.get('framework'), 'GRI'); assert.equal(writes, 0);
  h.unmount();
});
