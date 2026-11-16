// 실제 리뉴얼 컴포넌트와 useLoad를 실행한다. hooks·라우터·HTTP·지연 분석 패널은 대역이며 DOM/실서버 검사는 아니다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve as resolvePath } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const key = Symbol.for('terre.test.journey.renewal-documents');
const previous = Object.getOwnPropertyDescriptor(globalThis, key);
const previousDocument = Object.getOwnPropertyDescriptor(globalThis, 'document');
const CACHE_PREFIX = 'terre-renewal-documents-test-';
let server, cacheDir, active, current, components, ApiError;
const harnesses = [];
const same = (a, b) => a && b && a.length === b.length && a.every((value, i) => Object.is(value, b[i]));
const slot = initial => {
  assert.ok(active, 'hook은 컴포넌트 안에서 실행한다');
  const owner = active, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = initial();
  return { owner, index, value: owner.slots[index] };
};
const bridge = {
  useState(initial) {
    const { owner, index, value } = slot(() => typeof initial === 'function' ? initial() : initial);
    return [value, update => {
      const next = typeof update === 'function' ? update(owner.slots[index]) : update;
      if (!Object.is(next, owner.slots[index])) { owner.slots[index] = next; owner.harness.dirty = true; }
    }];
  },
  useRef(initial) { return slot(() => ({ current: initial })).value; },
  useMemo(fn, deps) {
    const memo = slot(() => ({ deps: undefined })).value;
    if (!same(memo.deps, deps)) { memo.deps = deps; memo.value = fn(); }
    return memo.value;
  },
  useCallback(fn, deps) { return bridge.useMemo(() => fn, deps); },
  useEffect(fn, deps) {
    const { owner, value } = slot(() => ({ deps: undefined, cleanup: null }));
    if (same(value.deps, deps)) return;
    value.deps = deps;
    owner.harness.effects.push(() => { value.cleanup?.(); value.cleanup = fn(); });
  },
  useSearchParams() {
    const h = current;
    h.setParams ??= update => {
      const params = new URLSearchParams(typeof update === 'function' ? update(new URLSearchParams(h.params)) : update);
      if (params.toString() !== h.params.toString()) { h.params = params; h.dirty = true; }
    };
    return [new URLSearchParams(h.params), h.setParams];
  },
  get me() { return current.me; },
  get sites() { return current.sites; },
  get params() { return current.routeParams; },
  get ui() { return current.ui; },
  get api() { return current.api; },
  navigate(to) { current.navigations.push(to); },
};

before(async () => {
  cacheDir = await mkdtemp(join(tmpdir(), CACHE_PREFIX));
  Object.defineProperty(globalThis, key, { configurable: true, value: bridge });
  Object.defineProperty(globalThis, 'document', { configurable: true, value: { title: '' } });
  const ref = "globalThis[Symbol.for('terre.test.journey.renewal-documents')]";
  const modules = {
    react: `const h=${ref}; export const useState=(...a)=>h.useState(...a),useRef=(...a)=>h.useRef(...a),useMemo=(...a)=>h.useMemo(...a),useCallback=(...a)=>h.useCallback(...a),useEffect=(...a)=>h.useEffect(...a),useLayoutEffect=useEffect,useId=()=>h.useRef('synthetic-id').current; export const lazy=()=>props=>({type:'analysis-panel',props}),Suspense='suspense';`,
    jsx: `export const Fragment=Symbol.for('react.fragment'); export const jsxDEV=(type,props,key)=>({type,props,key}),jsx=jsxDEV,jsxs=jsxDEV;`,
    router: `const h=${ref}; export const Link=({to,...props})=>({type:'a',props:{...props,href:to}}),useSearchParams=()=>h.useSearchParams(),useParams=()=>h.params,useNavigate=()=>to=>h.navigate(to),useLocation=()=>({pathname:'/materials'}),matchPath=()=>false,Routes='routes',Route='route',Outlet='outlet',Navigate='navigate';`,
    api: `const h=${ref}; export class ApiError extends Error { constructor(message,status=403){super(message);this.status=status;} } export const api=Object.fromEntries(['get','post','put','patch','del','download','putBytes','assertCurrent'].map(k=>[k,(...a)=>h.api[k](...a)]));`,
    auth: `const h=${ref}; export const useAuth=()=>({me:h.me,checked:true}),homeOf=role=>role==='ADMIN'?'/admin/users':'/home';`,
    ui: `export const useUI=()=>${ref}.ui;`,
    bound: `export const useBoundApi=()=>${ref}.api;`,
    shell: `export const Shell='shell',PageHead=({title,desc,crumb,right})=>({type:'header',props:{children:[crumb,title,desc,right]}});`,
    common: `export const Loading=({error})=>({type:'loading',props:{children:error??'불러오는 중'}}),Empty=({title,desc,action})=>({type:'empty',props:{children:[title,desc,action]}}),Spinner=()=>null,LockNote=()=>null;`,
    format: `export const byFw=()=>[],fwShort=x=>x,siteStatusText=()=>'',Src=({source})=>({type:'source',props:{children:source}}),DownloadIcon=()=>null,LockIcon=()=>null,Term=()=>null,EV_CSS={},EV_NAME={},EV_SOURCE={},EXPLAIN_NAME={},STATUS_CSS={},STATUS_NAME={};`,
    misc: `export const Icon=()=>null,Hero=()=>null,AssessmentFreshnessNote=()=>null,DocumentEntry=()=>null,ExplainModal=()=>null,FrameworksModal=()=>null,InputModal=()=>null,PlanModal=()=>null,useJobs=()=>({refresh(){}}),infoHint=()=>({});`,
    projectDeps: `export const gradeLabel=x=>x,attachObsMap=()=>null,detachObsMap=()=>{},RegionSearch=()=>null;`,
  };
  const appPages = {
    './pages/Login': 'Login', './pages/Welcome': 'PendingApproval,Welcome', './pages/Diagnosis': 'Diagnosis',
    './pages/Action': 'Action', './lib/panel': 'InPanel', './pages/Projects': 'ProjectDetailPage,Projects',
    './pages/admin/Users': 'AdminUsers', './pages/Monitoring': 'Monitoring,MonitoringReport', './pages/Review': 'Review',
    './pages/admin/Layers': 'AdminLayers', './pages/admin/Reference': 'AdminReference', './pages/admin/Materials': 'AdminMaterials',
    './pages/admin/Tables': 'AdminTables', './pages/admin/Uploads': 'AdminUploads', './pages/admin/Settings': 'AdminSettings',
    './pages/Legal': 'NotFound,Privacy,Terms', './pages/Home': 'Home', './pages/DocAnalysis': 'DocAnalysis',
  };
  const moduleId = name => `\0renewal-documents-${name}`;
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), cacheDir, configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react', 'react-router'] },
    plugins: [{ name: 'renewal-documents-hook-test', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return moduleId('react');
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return moduleId('jsx');
        if (id === 'react-router') return moduleId('router');
        const from = importer?.replaceAll('\\', '/');
        if (!from?.includes('/src/renewal/')) return;
        if (from.endsWith('/renewal/App.tsx') && appPages[id]) return moduleId(`page:${id}`);
        const target = resolvePath(dirname(from), id).replaceAll('\\', '/');
        if (target.endsWith('/renewal/lib/api')) return moduleId('api');
        if (target.endsWith('/renewal/lib/auth')) return moduleId('auth');
        if (target.endsWith('/renewal/lib/ui')) return moduleId('ui');
        if (target.endsWith('/renewal/lib/useBoundApi')) return moduleId('bound');
        if (target.endsWith('/renewal/layout/Shell')) return moduleId('shell');
        if (target.endsWith('/renewal/components/Common')) return moduleId('common');
        if (from.endsWith('/renewal/pages/Projects.tsx') && ['/lib/format', '/lib/map', '/components/RegionSearch'].some(s => target.endsWith(s))) return moduleId('projectDeps');
        if (target.endsWith('/renewal/lib/format')) return moduleId('format');
        if (['/components/Modals', '/components/Diagnosis', '/components/DocumentEntry', '/components/Hero', '/components/Icon', '/components/JobsDock', '/lib/term'].some(s => target.endsWith(s))) return moduleId('misc');
      },
      load(id) {
        if (id.startsWith(moduleId('page:'))) return appPages[id.slice(moduleId('page:').length)].split(',').map(name => `export const ${name}=()=>null;`).join('');
        return Object.entries(modules).find(([name]) => id === moduleId(name))?.[1];
      },
    }],
  });
  const [materials, evidence, report, connections, urls, app, api, docRequest, projects, analysis] = await Promise.all([
    server.ssrLoadModule('/src/renewal/pages/SiteMaterials.tsx'), server.ssrLoadModule('/src/renewal/pages/EvidenceFile.tsx'),
    server.ssrLoadModule('/src/renewal/pages/Report.tsx'), server.ssrLoadModule('/src/renewal/components/DocumentConnections.tsx'),
    server.ssrLoadModule('/src/renewal/lib/evidenceDocuments.ts'), server.ssrLoadModule('/src/renewal/App.tsx'), server.ssrLoadModule(moduleId('api')),
    server.ssrLoadModule('/src/renewal/components/DocRequest.tsx'), server.ssrLoadModule('/src/renewal/pages/Projects.tsx'),
    server.ssrLoadModule('/src/renewal/pages/DocAnalysis.tsx'),
  ]);
  components = { ...materials, ...evidence, ...report, ...connections, ...urls, ...app, ...docRequest, ...projects, ...analysis };
  ApiError = api.ApiError;
});

after(async () => {
  try {
    for (const h of harnesses) h.unmount();
    await server?.close();
  } finally {
    if (previous) Object.defineProperty(globalThis, key, previous); else delete globalThis[key];
    if (previousDocument) Object.defineProperty(globalThis, 'document', previousDocument); else delete globalThis.document;
    if (cacheDir) {
      const target = resolvePath(cacheDir);
      assert.equal(dirname(target), resolvePath(tmpdir()));
      assert.ok(basename(target).startsWith(CACHE_PREFIX));
      await rm(target, { recursive: true, force: true, maxRetries: 3, retryDelay: 100 });
    }
  }
});

const nodes = tree => Array.isArray(tree) ? tree.flatMap(nodes) : !tree || typeof tree !== 'object' ? [] : [tree, ...nodes(tree.props?.children)];
const text = tree => Array.isArray(tree) ? tree.map(text).join(' ') : tree == null || typeof tree === 'boolean' ? '' : typeof tree === 'object' ? text(tree.props?.children) : String(tree);
const corp = { id: 1, role: 'CORP', frameworks: ['TNFD'], org: { id: 10 }, onboarded: true };
const site = { id: 7, name: '합성 사업장', orgId: 10, areaHa: 1 };
function harness(Component, props = {}, { params = '', id, me = corp, sites = [site], deferSites = false } = {}) {
  const h = { params: new URLSearchParams(params), routeParams: { id }, me, owners: new Map(), effects: [], dirty: true,
    requests: [], navigations: [], modal: null, tree: null };
  h.api = Object.fromEntries(['get', 'post', 'put', 'patch', 'del', 'download', 'putBytes'].map(method => [method, (path, body) => {
    if (!deferSites && method === 'get' && path === '/sites') return Promise.resolve(structuredClone(sites));
    return new Promise((resolve, reject) => h.requests.push({ method, path, body, resolve, reject, done: false }));
  }]));
  h.api.assertCurrent = () => {};
  h.ui = { openModal(value) { h.modal = value; }, closeModal() { h.modal = null; }, toast() {}, fail() {} };
  const expand = (node, path = 'root') => {
    if (Array.isArray(node)) return node.map((child, i) => expand(child, `${path}.${child?.key ?? i}`));
    if (node == null || typeof node !== 'object') return node;
    if (typeof node.type === 'function') {
      const ownerKey = `${path}:${node.type.name}:${node.key ?? ''}`;
      h.seen.add(ownerKey);
      if (!h.owners.has(ownerKey)) h.owners.set(ownerKey, { harness: h, slots: [], cursor: 0 });
      const owner = h.owners.get(ownerKey), old = active;
      owner.cursor = 0; active = owner;
      let result;
      try { result = node.type(node.props); } finally { active = old; }
      return expand(result, `${ownerKey}.result`);
    }
    return { ...node, props: { ...node.props, children: expand(node.props?.children, `${path}.children`) } };
  };
  h.render = () => {
    current = h;
    for (let n = 0; n < 30; n++) {
      h.dirty = false;
      h.seen = new Set();
      h.tree = expand({ type: Component, props });
      for (const [ownerKey, owner] of h.owners) if (!h.seen.has(ownerKey)) {
        for (const value of owner.slots) value?.cleanup?.();
        h.owners.delete(ownerKey);
      }
      for (const effect of h.effects.splice(0)) effect();
      if (!h.dirty) return h.tree;
    }
    throw new Error('문서 화면 상태가 안정화되지 않았다');
  };
  h.settle = async () => { for (let n = 0; n < 12; n++) { await Promise.resolve(); if (h.dirty) h.render(); } };
  h.update = value => { Object.assign(props, value); h.render(); };
  h.reply = (path, value) => {
    const request = h.requests.find(r => r.path === path && !r.done);
    assert.ok(request, `${path} 요청이 있어야 한다`); request.done = true; request.resolve(structuredClone(value));
  };
  h.fail = (path, message) => {
    const request = h.requests.find(r => r.path === path && !r.done);
    assert.ok(request, `${path} 요청이 있어야 한다`); request.done = true; request.reject(new ApiError(message));
  };
  h.find = predicate => { const result = nodes(h.tree).find(predicate); assert.ok(result, '해당 화면 요소가 있어야 한다'); return result; };
  h.button = label => h.find(n => n.type === 'button' && text(n).trim() === label);
  h.unmount = () => { for (const owner of h.owners.values()) for (const value of owner.slots) value?.cleanup?.(); };
  harnesses.push(h); h.render();
  return h;
}
const file = (extra = {}) => ({ id: 31, uploadId: 501, fileName: '원본.pdf', role: 'ORIGINAL', mime: 'application/pdf', sizeBytes: 2048, sha256: 'synthetic', ...extra });
const summary = (extra = {}) => ({ id: 21, siteId: 7, siteName: site.name, orgId: 10, kind: 'DOCUMENT', title: '사업장 원본 보고서',
  reportYear: 2025, surveyRound: null, referenceDate: null, status: 'REGISTERED', fileCount: 1, sizeBytes: 2048,
  createdAt: '2026-11-10T00:00:00Z', ...extra });
const detail = (extra = {}) => ({ summary: summary(), editable: true, revisionId: 102, revisionNo: 2, reportYear: 2025, surveyRound: null,
  surveyScope: null, referenceDate: null, status: 'REGISTERED', extractNotes: [], files: [file()], values: [], surveyRows: [],
  revisions: [{ id: 101, revisionNo: 1, current: false, createdAt: '2026-11-09T00:00:00Z', status: 'REGISTERED' },
    { id: 102, revisionNo: 2, current: true, createdAt: '2026-11-10T00:00:00Z', status: 'REGISTERED' }], evidenceLinks: [], ...extra });
const evidence = (extra = {}) => ({ id: 1, siteId: null, siteName: null, valueText: '원문 근거', fileName: '공시 근거.pdf', uploadId: 501,
  sourceLabel: '기업 입력', confidence: 'DECLARED', verification: 'UNVERIFIED', ...extra });
const run = (extra = {}) => ({ id: 401, fileId: 31, fileName: '과거 판 분석.pdf', framework: 'TNFD', status: 'SUCCEEDED',
  createdAt: '2026-11-10T00:00:00Z', candidates: 1, pageCount: 2, ...extra });
const source = (extra = {}) => ({ materialId: 21, fileId: 31, fileName: '원본.pdf', title: '보고서', siteId: 7, kind: 'DOCUMENT', ...extra });
const openHistory = h => {
  h.find(n => n.type === 'details' && n.props.className === 'credit file-analysis-history').props.onToggle({ currentTarget: { open: true } });
  h.render();
  return h.find(n => n.type === 'analysis-panel').props;
};

test('사업장 문서는 등록된 자료만 조회하고 기존 공시 첨부의 전체 목록을 만들지 않는다', async () => {
  const h = harness(components.SiteMaterials);
  await h.settle();
  h.reply('/sites/7/materials', [summary()]);
  h.reply('/doc-sources?siteId=7&includeImages=true', []); await h.settle();
  // 목록 변경으로 다시 읽은 출처 응답까지 반영한다.
  for (const request of h.requests.filter(r => !r.done)) { request.done = true; request.resolve([]); }
  await h.settle();
  assert.ok(text(h.tree).includes('사업장 원본 보고서'));
  assert.ok(nodes(h.tree).some(n => n.type === 'a' && n.props.href === '/materials/21'));
  assert.ok(!text(h.tree).includes('기존 근거 파일'));
  assert.ok(!h.requests.some(r => r.path.startsWith('/legacy/uploads')));
});

for (const otherSites of [[], [site]]) test(`등록 직후 첨부는 ${otherSites.length ? '다른 사업장이 있어도' : '첫 사업장에서도'} 신규 사업장으로 한 번만 연다`, async () => {
  const created = { ...site, id: 8, name: '새 사업장' };
  const h = harness(components.SiteMaterials, {}, { params: 'site=8&org=10&add=DOCUMENT', deferSites: true });
  assert.equal(h.modal, null);
  h.reply('/sites', [...otherSites, created]); await h.settle();
  assert.equal(h.modal.props.site.id, created.id);
  assert.equal(h.modal.props.kind, 'DOCUMENT');
  assert.equal(h.params.get('add'), null);
  assert.ok(h.requests.some(r => r.path === '/sites/8/materials'));
  assert.ok(!h.requests.some(r => r.path === '/sites/7/materials'));

  h.ui.closeModal(); h.render();
  assert.equal(h.modal, null);
  const refreshed = harness(components.SiteMaterials, {}, { params: h.params.toString(), sites: [...otherSites, created] });
  await refreshed.settle();
  assert.equal(refreshed.modal, null);

  const beforeBack = harness(components.SiteMaterials, {}, { params: 'site=8&org=10&add=DOCUMENT', sites: [...otherSites, created] });
  await beforeBack.settle();
  assert.ok(beforeBack.modal);
  beforeBack.unmount();
  assert.equal(beforeBack.modal, null);
});

test('등록한 사업장을 확인할 수 없으면 다른 사업장의 첨부를 열지 않는다', async () => {
  for (const params of ['site=8&org=10&add=DOCUMENT', 'site=7&org=99&add=DOCUMENT']) {
    const h = harness(components.SiteMaterials, {}, { params });
    await h.settle();
    assert.equal(h.modal, null);
    assert.ok(text(h.tree).includes('등록한 사업장을 확인할 수 없습니다'));
    assert.ok(!h.requests.some(r => r.path.endsWith('/materials')));
  }
});

test('보고서의 새 문서 올리기는 기존 사업장 문서 첨부를 연다', async () => {
  const picker = harness(components.DocPickerModal, { siteId: site.id, framework: 'TNFD' });
  picker.reply('/doc-sources?siteId=7&includeImages=true', []); await picker.settle();
  picker.find(n => n.type === 'button' && text(n).includes('새 문서 올리기')).props.onClick();
  const [destination] = picker.navigations;
  assert.equal(destination, '/materials?site=7&add=DOCUMENT');
  const h = harness(components.SiteMaterials, {}, { params: destination.split('?')[1] });
  await h.settle();
  assert.equal(h.modal.props.site.id, site.id);
  assert.equal(h.modal.props.kind, 'DOCUMENT');
});

for (const siteId of [null, 7]) test(`공시 첨부 PDF 이력은 파일·항목·${siteId == null ? '기업 공통' : '사업장'} 범위를 유지한다`, () => {
  const h = harness(components.EvidenceLine, { e: evidence({ siteId, siteName: siteId ? site.name : null }), siteView: true, indicatorId: 81, framework: 'ESRS_E4' }, { params: 'site=999' });
  assert.equal(h.requests.length, 0, '이력을 펼치기 전에는 분석 요청이 없다');
  const link = h.find(n => n.type === 'a' && text(n) === '첨부 문서 보기').props.href;
  const url = new URL(link, 'https://example.test');
  assert.equal(url.pathname, '/evidence/files/501');
  assert.equal(url.searchParams.get('fw'), 'ESRS_E4');
  assert.equal(url.searchParams.get('evidence'), '81');
  assert.equal(url.searchParams.get('site'), siteId == null ? null : String(siteId));
  assert.equal(url.searchParams.get('scopeSite'), siteId == null ? null : String(siteId));
  const panel = openHistory(h);
  assert.equal(panel.uploadId, 501); assert.deepEqual(panel.defaultIndicatorIds, [81]);
  assert.equal(panel.siteId, siteId); assert.equal(panel.historyOnly, true);
});

test('근거 출처의 이전 판·파일·명확한 쪽수를 보존하고 일반 첨부 링크와 구분한다', () => {
  const h = harness(components.EvidenceLine, { e: evidence({ materialId: 21, materialFileId: 31, materialRevisionNo: 1, pageRef: '12쪽' }), siteView: false, indicatorId: 81, framework: 'TNFD' });
  assert.equal(h.find(n => n.type === 'a' && text(n).includes('근거 문서 보기')).props.href, '/materials/21?revision=1&file=31&page=12#file-31');
  assert.ok(!text(h.tree).includes('첨부 문서 보기'));
  for (const pageRef of [null, '3~5쪽', '본문 3쪽']) {
    const ambiguous = harness(components.EvidenceLine, { e: evidence({ materialId: 21, materialFileId: 31, materialRevisionNo: 1, pageRef }), siteView: false, indicatorId: 81, framework: 'TNFD' });
    assert.equal(ambiguous.find(n => n.type === 'a' && text(n).includes('근거 문서 보기')).props.href, '/materials/21?revision=1&file=31#file-31', '불명확한 쪽수로 임의의 PDF 페이지를 고르지 않는다');
  }
  const noFile = harness(components.EvidenceLine, { e: evidence({ materialId: 21, materialRevisionNo: 1 }), siteView: false, indicatorId: 81, framework: 'TNFD' });
  assert.ok(text(noFile.tree).includes('첨부 문서 보기'), '출처 식별자가 불완전하면 존재하지 않는 문서 링크를 만들지 않는다');
});

test('문서의 실제 연결만 해당 공시 기준·항목·사업장 범위로 돌아간다', () => {
  const links = [{ framework: 'GRI', indicatorId: 81, siteId: 7, siteName: site.name, code: '101-5', name: '사업장 면적', fileId: 31, pageRef: '12쪽' },
    { framework: 'ESRS_E4', indicatorId: 82, siteId: null, siteName: null, code: 'E4-1', name: '기업 방침', fileId: 31, pageRef: null }];
  const h = harness(components.DocumentConnections, { links });
  assert.deepEqual(nodes(h.tree).filter(n => n.type === 'a').map(n => n.props.href), [
    '/report?fw=GRI&evidence=81&site=7&scopeSite=7', '/report?fw=ESRS_E4&evidence=82',
  ]);
  assert.ok(text(h.tree).includes('기업 공통')); assert.ok(text(h.tree).includes('12쪽'));
  assert.equal(harness(components.DocumentConnections, { links: [] }).tree, null, '미연결 문서에 가짜 연결을 표시하지 않는다');
});

test('과거 공시 첨부는 단건 메타를 읽고 저장된 범위로 분석 이력과 복귀 링크를 연다', async () => {
  const h = harness(components.EvidenceFilePage, {}, { id: '501', params: 'fw=GRI&evidence=81&site=7' });
  assert.deepEqual(h.requests.map(r => r.path), ['/legacy/uploads/501']);
  h.reply('/legacy/uploads/501', { id: 501, fileName: '공시 근거.pdf', mime: 'application/pdf', sizeBytes: 2048, createdAt: '2026-11-10T00:00:00Z', analyses: 2 });
  await h.settle();
  assert.equal(h.find(n => n.type === 'a' && text(n) === '공시 항목으로').props.href, '/report?fw=GRI&evidence=81&site=7&scopeSite=7');
  assert.equal(h.find(n => n.type === 'a' && text(n) === '원본 내려받기').props.href, '/api/v1/uploads/501/file');
  const panel = openHistory(h);
  assert.equal(panel.uploadId, 501); assert.equal(panel.siteId, 7); assert.deepEqual(panel.defaultIndicatorIds, [81]);
  assert.ok(!h.requests.some(r => r.path === '/legacy/uploads'));
});

test('권한 오류는 원인·재시도를 유지하고 다른 첨부의 전체 목록으로 우회하지 않는다', async () => {
  const h = harness(components.EvidenceFilePage, {}, { id: '501', params: 'fw=TNFD&evidence=81' });
  h.fail('/legacy/uploads/501', '이 파일을 볼 권한이 없습니다'); await h.settle();
  assert.ok(text(h.tree).includes('이 파일을 볼 권한이 없습니다'));
  assert.ok(!nodes(h.tree).some(n => n.type === 'analysis-panel'));
  h.button('다시 불러오기').props.onClick(); h.render();
  assert.deepEqual(h.requests.map(r => r.path), ['/legacy/uploads/501', '/legacy/uploads/501']);
  assert.equal(h.find(n => n.type === 'a' && text(n) === '공시 항목으로').props.href, '/report?fw=TNFD&evidence=81');
});

test('과거 판 선택은 URL에 반영되고 원본 앵커·쪽수·이력은 남기며 편집·새 분석은 숨긴다', async () => {
  const h = harness(components.MaterialPage, {}, { id: '21', params: 'revision=1&file=31&page=12' });
  h.reply('/site-materials/21?revision=1', detail({ editable: false, revisionId: 101, revisionNo: 1 })); await h.settle();
  assert.ok(h.requests.some(r => r.path === '/site-materials/21?revision=1'));
  assert.ok(nodes(h.tree).some(n => n.props.id === 'file-31'));
  assert.ok(nodes(h.tree).some(n => n.type === 'a' && n.props.href === '/api/v1/renewal/site-materials/files/31/content#page=12'));
  assert.ok(!text(h.tree).includes('파일 다시 올리기')); assert.ok(!text(h.tree).includes('문서 삭제'));
  assert.ok(!text(h.tree).includes('이 문서에서 근거 찾기'));
  assert.ok(text(h.tree).includes('문서 분석 이력'));
  assert.ok(!h.requests.some(r => r.path.startsWith('/doc-sources')), '과거 판을 볼 때 지금 판의 분석 출처를 가져오지 않는다');
  h.reply('/materials/21/analyses', [run(), run({ id: 402, fileId: 32, fileName: '지금 판 분석.pdf' })]); await h.settle();
  assert.ok(text(h.tree).includes('과거 판 분석.pdf'));
  assert.ok(!text(h.tree).includes('지금 판 분석.pdf'), '선택한 판에 없는 파일의 분석은 섞지 않는다');
  h.button('지금 판으로').props.onClick(); h.render();
  assert.equal(h.params.get('revision'), null);
  h.reply('/site-materials/21', detail()); await h.settle();
  h.button('보기').props.onClick(); h.render();
  assert.equal(h.params.get('revision'), '1');
  assert.equal(h.requests.filter(r => r.path === '/site-materials/21?revision=1').length, 2);
});

test('숫자 쪽수는 선택한 원본 파일에만 적용하고 다른 파일·잘못된 쪽수로 옮기지 않는다', () => {
  const e = evidence({ materialId: 21, materialFileId: 31, materialRevisionNo: 1, pageRef: '3' });
  const from = harness(components.EvidenceLine, { e, siteView: false, indicatorId: 81, framework: 'TNFD' });
  const url = new URL(from.find(n => n.type === 'a' && text(n).includes('근거 문서 보기')).props.href, 'https://example.test');
  const h = harness(components.FileList, { files: [file(), file({ id: 32, fileName: '다른 원본.pdf' })] }, { params: url.search });
  const originals = () => nodes(h.tree).filter(n => n.type === 'a').map(n => n.props.href);
  assert.deepEqual(originals(), ['/api/v1/renewal/site-materials/files/31/content#page=3', '/api/v1/renewal/site-materials/files/32/content']);
  h.params = new URLSearchParams('file=32&page=0'); h.render();
  assert.deepEqual(originals(), ['/api/v1/renewal/site-materials/files/31/content', '/api/v1/renewal/site-materials/files/32/content']);
});

test('문서 파일을 다시 올린 뒤에는 새 판의 출처를 다시 읽어 새 원본으로 분석을 요청한다', async () => {
  const h = harness(components.MaterialPage, {}, { id: '21' });
  h.reply('/site-materials/21', detail()); await h.settle();
  h.reply('/doc-sources?siteId=7&includeImages=true', [source()]);
  h.reply('/materials/21/analyses', [run()]); await h.settle();
  h.button('파일 다시 올리기').props.onClick();
  h.modal.props.onDone(); h.render();
  h.reply('/site-materials/21', detail({ revisionId: 103, revisionNo: 3, files: [file({ id: 32, uploadId: 502, fileName: '새 원본.pdf' })] })); await h.settle();
  assert.equal(h.requests.filter(r => r.path === '/doc-sources?siteId=7&includeImages=true').length, 2);
  h.reply('/doc-sources?siteId=7&includeImages=true', [source({ fileId: 32, fileName: '새 원본.pdf' })]);
  h.reply('/materials/21/analyses', [run(), run({ id: 402, fileId: 32, fileName: '새 판 분석.pdf' })]); await h.settle();
  assert.ok(!text(h.tree).includes('과거 판 분석.pdf'));
  assert.ok(text(h.tree).includes('새 판 분석.pdf'));
  h.button('이 문서에서 근거 찾기').props.onClick();
  assert.equal(h.modal.props.source.fileId, 32);
  assert.equal(h.modal.props.source.fileName, '새 원본.pdf');
  assert.ok(h.requests.every(r => r.method === 'get'), '맡기기 전에는 분석 POST를 보내지 않는다');
});

test('문서 분석 이력의 조회 실패는 재시도할 수 있고 늦은 이전 문서 응답은 버린다', async () => {
  const h = harness(components.MaterialAiPanel, { materialId: 21, siteId: 7, kind: 'DOCUMENT', readOnly: true, fileIds: [31] });
  h.fail('/materials/21/analyses', '분석 이력 조회 실패'); await h.settle();
  assert.ok(text(h.tree).includes('분석 이력을 불러오지 못했습니다'));
  h.button('다시 불러오기').props.onClick(); h.render();
  h.update({ materialId: 22, fileIds: [32] });
  h.reply('/materials/22/analyses', [run({ id: 402, fileId: 32, fileName: '선택한 문서.pdf' })]); await h.settle();
  assert.ok(!text(h.tree).includes('분석 이력을 불러오지 못했습니다'));
  h.reply('/materials/21/analyses', [run({ fileId: 32, fileName: '늦은 다른 문서.pdf' })]); await h.settle();
  assert.ok(text(h.tree).includes('선택한 문서.pdf'));
  assert.ok(!text(h.tree).includes('늦은 다른 문서.pdf'));
  assert.ok(!h.requests.some(r => r.path.startsWith('/doc-sources')));
});

test('비PDF·미연결 파일은 원본을 보존하고 PDF 분석 이력을 만들지 않는다', () => {
  const h = harness(components.FileList, { files: [file({ fileName: '조사표.xlsx', mime: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }), file({ id: 32, uploadId: null })], siteId: 7 });
  assert.ok(text(h.tree).includes('조사표.xlsx')); assert.ok(text(h.tree).includes('내려받기'));
  assert.ok(nodes(h.tree).some(n => n.type === 'a' && n.props.href === '/api/v1/renewal/site-materials/files/31/content'));
  assert.ok(!nodes(h.tree).some(n => n.type === 'details'));
  assert.equal(h.requests.length, 0);
});

for (const kind of ['IBAT', 'WWF_BRF']) test(`${kind} 유료 자료는 PDF가 있어도 AI 조회·전송 경로를 노출하지 않는다`, async () => {
  const h = harness(components.MaterialPage, {}, { id: '21', sites: [] });
  const d = detail({ summary: summary({ kind }), referenceDate: '2026-11-10' });
  h.reply('/site-materials/21', d); await h.settle();
  h.reply('/site-materials/21', d); await h.settle();
  assert.ok(text(h.tree).includes('열람용 유료 자료라 AI 로 보내지 않습니다'));
  assert.ok(!nodes(h.tree).some(n => n.props.className === 'credit file-analysis-history'));
  assert.ok(!h.requests.some(r => r.path.includes('/analyses') || r.path.includes('/doc-sources')));
  assert.ok(h.requests.every(r => r.method === 'get'));
});

test('새 첨부 화면은 기업 역할에만 열리고 기존 관리자 첨부 경로는 유지한다', () => {
  const h = harness(components.App);
  const direct = h.find(n => n.type === 'route' && n.props.path === '/evidence/files/:id').props.element;
  const legacy = h.find(n => n.type === 'route' && n.props.path === '/materials/legacy/:id').props.element;
  current = h;
  assert.equal(direct.type(direct.props).props.children.type, components.EvidenceFilePage);
  h.me = { ...corp, role: 'ADMIN' };
  assert.equal(direct.type(direct.props).type, 'navigate');
  assert.equal(legacy.type(legacy.props).props.children.type, components.EvidenceFilePage);
});

test('이미지도 PDF와 같은 공시 항목 분석으로 맡기고 OCR은 내부 단계로 안내한다', async () => {
  const h = harness(components.MaterialPage, {}, { id: '21' });
  const png = file({ fileName: '현장.png', mime: 'image/png', uploadId: null });
  h.reply('/site-materials/21', detail({ files: [png] }));
  await h.settle();
  h.reply('/doc-sources?siteId=7&includeImages=true', [source({ fileName: png.fileName, mime: png.mime })]);
  h.reply('/materials/21/analyses', []);
  await h.settle();
  assert.ok(!text(h.tree).includes('글자 읽기 맡기기'));
  h.button('이 문서에서 근거 찾기').props.onClick();
  const form = harness(h.modal.type, h.modal.props);
  form.reply('/frameworks', [{ code: 'TNFD' }]);
  form.reply('/materials/21/pages-info?fileId=31', { pageCount: 1, textPages: 0, scanPages: 1 });
  form.reply('/materials/21/analysis-targets?framework=TNFD', [{ id: 10, code: 'A', name: '합성 지표' }]);
  await form.settle();
  assert.ok(text(form.tree).includes('이미지의 글자를 읽은 뒤 공시 항목의 근거를 찾습니다'));
  assert.ok(text(form.tree).includes('SSAFY GMS(외부 AI)'));
  const submitted = form.button('분석 맡기기').props.onClick();
  assert.deepEqual(form.requests.find(r => r.method === 'post').body, { framework: 'TNFD', indicatorIds: null, fileId: 31 });
  form.reply('/materials/21/analyses', { brief: { id: 501 } });
  await submitted;
  assert.deepEqual(form.navigations, ['/analyses/501']);
});

test('컨설턴트의 공유 이미지도 고객사의 공시 기준으로 분석하고 외부 전송을 안내한다', async () => {
  const h = harness(components.RequestModal, {
    source: source({ fileName: '현장.jpg', mime: 'image/jpeg' }), framework: 'TNFD',
  }, { me: { ...corp, role: 'CONSULTANT', org: {}, frameworks: [] } });
  h.reply('/materials/21/analysis-frameworks', [{ code: 'GRI101' }]);
  h.reply('/materials/21/pages-info?fileId=31', { pageCount: 1, textPages: 0, scanPages: 1 });
  await h.settle();
  h.reply('/materials/21/analysis-targets?framework=GRI101', [{ id: 10, code: 'A', name: '합성 지표' }]);
  await h.settle();
  assert.ok(text(h.tree).includes('이미지에서 인식한 글자가'));
  const pending = h.button('분석 맡기기').props.onClick();
  assert.deepEqual(h.requests.find(r => r.method === 'post').body, { framework: 'GRI101', indicatorIds: null, fileId: 31 });
  h.reply('/materials/21/analyses', { brief: { id: 502 } });
  await pending;
  assert.deepEqual(h.navigations, ['/analyses/502']);
});

for (const [ocrPending, imageOnly, expected] of [[1, 0, false], [0, 1, false], [0, 0, true]]) {
  test(`OCR 대기 ${ocrPending}·대조 전 ${imageOnly}개인 분석의 완료 알림은 처리 상태에 맞춘다`, async () => {
    const h = harness(components.DocAnalysis, {}, { id: '501' });
    h.reply('/analyses/501', { brief: run({ id: 501, framework: 'OCR', status: 'SUCCEEDED', seen: false, ocrPending, imageOnly }), imageBlocks: [] });
    await h.settle();
    assert.equal(h.requests.some(r => r.path === '/analyses/501/seen'), expected);
  });
}

for (const [status, expected] of [
  ['SUCCEEDED', '글자 읽기 완료'], ['NO_EVIDENCE', '읽을 수 있는 글자가 없어요'], ['FAILED', '이미지의 글자를 읽지 못했어요'],
]) test(`이미지 판독 결과 화면이 ${status} 상태를 구분한다`, async () => {
  const h = harness(components.DocAnalysis, {}, { id: '501' });
  const lines = [
    { text: '방류수 8.1 mg/L', region: [0.1, 0.2, 0.6, 0.3], confidence: 0.92 },
    { text: '소음 32.2 dB', region: [0.1, 0.4, 0.6, 0.5], confidence: 0.97 },
  ];
  h.reply('/analyses/501', {
    brief: run({ id: 501, materialId: 21, siteName: site.name, title: '현장.png', fileName: '현장.png', framework: 'OCR',
      status, seen: true, ocrPending: 0, errorCode: status === 'FAILED' ? 'OCR_UNAVAILABLE' : null }),
    imageBlocks: status === 'SUCCEEDED' ? lines : [],
  });
  await h.settle();
  assert.ok(text(h.tree).includes(expected));
  h.find(n => n.type === 'img' && n.props.src === '/api/v1/renewal/analyses/501/pages/1');
  h.find(n => n.type === 'a' && /files\/31\/content$/.test(n.props.href));
  if (status === 'SUCCEEDED') {
    assert.equal(h.button(lines[0].text).props['aria-pressed'], true);
    h.button(lines[1].text).props.onClick();
    h.render();
    assert.equal(h.button(lines[1].text).props['aria-pressed'], true);
    assert.equal(h.find(n => n.type === 'span' && n.props.className.startsWith('box')).props.style.top, '40%');
  }
  if (status === 'FAILED') {
    const retried = h.button('다시 읽기').props.onClick();
    h.reply('/analyses/501/retry', {
      brief: run({ id: 501, materialId: 21, siteName: site.name, title: '현장.png', fileName: '현장.png',
        framework: 'OCR', status: 'QUEUED', seen: false, ocrPending: 1, errorCode: null }),
      attempts: 2, imageBlocks: [],
    });
    await retried;
    await h.settle();
    assert.ok(text(h.tree).includes('글자 읽기 대기 중'));
    assert.equal(h.requests.filter(r => r.path === '/analyses/501').length, 1);
  }
});

test('판 번호는 양의 안전 정수만 허용한다', () => {
  assert.equal(components.documentRevision('2'), 2);
  for (const value of [null, '', '0', '-1', '1.5', '01', '2e1', '9007199254740992']) assert.equal(components.documentRevision(value), null);
});

const consultant = { ...corp, role: 'CONSULTANT', org: {}, frameworks: [] };

test('담당 프로젝트의 문서만 링크하고 컨설턴트가 첨부를 수정하지 못한다', async () => {
  const p = harness(components.ProjectAnalysisDocuments, { projectId: 12 }, { me: consultant });
  p.reply('/projects/12/analysis-documents', [summary()]); await p.settle();
  const link = p.find(n => n.type === 'a' && n.props.href === '/materials/21?project=12');
  assert.ok(text(link).includes('사업장 원본 보고서'));
  p.update({ projectId: 13 }); p.reply('/projects/13/analysis-documents', []); await p.settle();
  assert.ok(!text(p.tree).includes('사업장 원본 보고서'));
  const h = harness(components.MaterialPage, {}, { id: '21', params: 'project=12', me: consultant });
  h.reply('/site-materials/21', detail({ editable: false, revisions: [], files: [file({ uploadId: null })] })); await h.settle();
  h.reply('/doc-sources?siteId=7&includeImages=true', [source()]);
  h.reply('/materials/21/analyses', [run()]); await h.settle();
  assert.ok(h.button('이 문서에서 근거 찾기'));
  assert.ok(h.requests.some(r => r.path.includes('includeImages=true')), '컨설턴트도 서버가 허용한 공유 이미지와 PDF를 분석한다');
  assert.ok(!text(h.tree).includes('문서 삭제'));
  assert.ok(!text(h.tree).includes('컨설턴트 공유'));
  assert.ok(h.find(n => n.type === 'a' && n.props.href === '/projects/12'));
  const denied = harness(components.MaterialPage, {}, { id: '99', me: consultant });
  denied.fail('/site-materials/99', '자료를 찾을 수 없습니다'); await denied.settle();
  assert.ok(text(denied.tree).includes('자료를 찾을 수 없습니다'));
  assert.ok(!denied.requests.some(r => r.path.endsWith('/analyses')));
});

test('컨설턴트는 문서 기업의 공시 기준으로 기존 분석을 요청하고 결과로 이동한다', async () => {
  const h = harness(components.RequestModal, { source: source(), framework: 'TNFD' }, { me: consultant });
  assert.ok(!h.requests.some(r => r.path.includes('analysis-targets')));
  h.reply('/materials/21/analysis-frameworks', [{ code: 'GRI101' }]);
  h.reply('/materials/21/pages-info?fileId=31', { pageCount: 2, textPages: 2, scanPages: 0, errorCode: null });
  await h.settle();
  h.reply('/materials/21/analysis-targets?framework=GRI101', [{ id: 10, code: 'X', name: '합성 지표' }]);
  await h.settle();
  const ask = h.button('분석 맡기기');
  assert.equal(ask.props.disabled, false);
  const pending = ask.props.onClick();
  const write = h.requests.find(r => r.method === 'post');
  assert.deepEqual(write.body, { framework: 'GRI101', indicatorIds: null, fileId: 31 });
  h.reply('/materials/21/analyses', { brief: run({ status: 'QUEUED' }) }); await pending; await h.settle();
  assert.deepEqual(h.navigations, ['/analyses/401']);
});

test('컨설턴트는 보고서의 승인 출처를 공유 문서에서 열고 일반 첨부 경로는 사용하지 않는다', () => {
  const e = evidence({ materialId: 21, materialFileId: 31, materialRevisionNo: 1, pageRef: '12쪽',
    valueText: null, valueNum: 12, unit: 'm²' });
  const h = harness(components.EvidenceLine, { e, siteView: true, indicatorId: 81, framework: 'TNFD' }, { me: consultant });
  assert.match(text(h.tree), /12 m²/);
  const links = nodes(h.tree).map(n => n.props?.to ?? n.props?.href).filter(Boolean);
  assert.ok(links.includes('/materials/21?revision=1&file=31&page=12#file-31'));
  assert.ok(!links.some(link => link.includes('/uploads/')));
  assert.ok(!text(h.tree).includes('분석 이력'));
});

test('컨설턴트는 기업의 TNFD 미충족 항목으로 공유 문서 분석을 요청한다', async () => {
  const h = harness(components.RequestModal, { source: source(), framework: 'TNFD' }, { me: consultant });
  h.reply('/materials/21/analysis-frameworks', [{ code: 'TNFD' }]);
  h.reply('/materials/21/pages-info?fileId=31', { pageCount: 2, textPages: 2, scanPages: 0, errorCode: null });
  await h.settle();
  h.reply('/materials/21/analysis-targets?framework=TNFD', [{ id: 10, code: 'TNFD-RIMB-1', name: '기업 전체 관리 절차' }]);
  await h.settle();
  assert.match(text(h.tree), /기업 전체 관리 절차/);
  assert.equal(h.button('분석 맡기기').props.disabled, false);
  const pending = h.button('분석 맡기기').props.onClick();
  assert.deepEqual(h.requests.find(r => r.method === 'post').body, { framework: 'TNFD', indicatorIds: null, fileId: 31 });
  h.reply('/materials/21/analyses', { brief: run({ status: 'QUEUED' }) });
  await pending; await h.settle();
  assert.deepEqual(h.navigations, ['/analyses/401']);
});

test('컨설턴트의 TNFD 기업 전체 후보는 조회하되 기업 공통 근거를 직접 승인하지 않는다', async () => {
  const h = harness(components.DocAnalysis, {}, { id: '401', me: consultant });
  h.reply('/analyses/401', {
    brief: run({ materialId: 21, siteId: 7, siteName: site.name, title: '합성 문서', pagesDone: 2, pagesFailed: 0 }),
    candidates: [{ ordinal: 0, indicatorId: 10, page: 1, quote: '관련 부서 협의체가 이행 현황을 검토했다', statementKind: 'DOCUMENTED',
      source: 'TEXT', checkState: 'TEXT_MATCHED', reviewNotes: [], measurements: [], ranges: [], regions: [], dismissed: false }],
    indicators: [{ id: 10, code: 'TNFD-RIMB-1', name: '기업 전체 관리 절차', inputType: 'text', siteScoped: false }],
    pages: [{ page: 1, kind: 'TEXT', ai: 'DONE', ocr: 'NONE' }], units: [],
  });
  await h.settle();
  assert.match(text(h.tree), /관련 부서 협의체가 이행 현황을 검토했다/);
  assert.match(text(h.tree), /기업 전체 항목은 기업 담당자가 원문을 확인한 뒤 보고서에서 근거를 입력해야 합니다/);
  assert.ok(!nodes(h.tree).some(n => n.type === 'button' && ['공시 근거 승인', '근거 채우기'].includes(text(n))));
  assert.equal(h.requests.filter(r => r.method === 'post').length, 0);
});

test('숫자만 OCR과 일치한 후보는 컨설턴트가 승인할 수 없다', async () => {
  const h = harness(components.DocAnalysis, {}, { id: '401', me: consultant });
  h.reply('/analyses/401', {
    brief: run({ materialId: 21, siteId: 7, siteName: site.name, title: '합성 문서', pagesDone: 2, pagesFailed: 0 }),
    candidates: [{ ordinal: 0, indicatorId: 10, page: 1, quote: '복원 면적 12 ha', statementKind: 'DOCUMENTED',
      source: 'IMAGE', checkState: 'OCR_NUMBERS', reviewNotes: [], ranges: [], regions: [], dismissed: false,
      measurements: [{ kind: 'ACTUAL', metric: '복원 면적', value: '12', unit: 'ha' }] }],
    indicators: [{ id: 10, name: '복원 면적', inputType: 'number', siteScoped: true }],
    pages: [{ page: 1, kind: 'SCAN', ai: 'DONE', ocr: 'DONE' }], units: [],
  });
  await h.settle();
  assert.match(text(h.tree), /숫자는 글자 인식과 대조됨/);
  assert.ok(!nodes(h.tree).some(n => n.type === 'button' && text(n) === '공시 근거 승인'));
  assert.equal(h.requests.filter(r => r.method === 'post').length, 0);
});

for (const checkState of ['OCR_NUMBERS', 'OCR_MISMATCH']) {
  test(`${checkState}의 문장 위치는 표시하되 완전 대조나 승인 가능으로 바꾸지 않는다`, async () => {
    const h = harness(components.DocAnalysis, {}, { id: '401', me: consultant });
    const regions = [[0.1, 0.2, 0.4, 0.23], [0.1, 0.24, 0.38, 0.27]];
    h.reply('/analyses/401', {
      brief: run({ materialId: 21, siteId: 7, siteName: site.name, title: '합성 문서', pagesDone: 1, pagesFailed: 0 }),
      candidates: [{ ordinal: 0, indicatorId: 10, page: 1, quote: '환경 관련 전략을 승인하고 주요 활동을 관리했습니다', statementKind: 'DOCUMENTED',
        source: 'IMAGE', checkState, reviewNotes: [], measurements: [], ranges: [], regions, dismissed: false }],
      indicators: [{ id: 10, name: '합성 지표', inputType: 'text', siteScoped: true }],
      pages: [{ page: 1, kind: 'SCAN', ai: 'DONE', ocr: 'DONE' }], units: [],
    });
    await h.settle();
    assert.match(text(h.tree), /비슷한 원문 위치를 표시했습니다\. 다른 글자가 있는지 확인하세요\./);
    assert.match(text(h.tree), checkState === 'OCR_NUMBERS' ? /숫자는 글자 인식과 대조됨/ : /AI 와 글자 인식이 다르게 읽음/);
    const boxes = nodes(h.tree).filter(n => n.type === 'span' && /^box(?: |$)/.test(n.props.className ?? ''));
    assert.equal(boxes.length, 2);
    assert.deepEqual(boxes.map(n => n.props.style), regions.map(r => ({ left: `${r[0] * 100}%`, top: `${r[1] * 100}%`, width: `${(r[2] - r[0]) * 100}%`, height: `${(r[3] - r[1]) * 100}%` })));
    assert.ok(boxes.every(n => n.props['aria-hidden'] === 'true'));
    assert.ok(!nodes(h.tree).some(n => n.type === 'button' && text(n) === '공시 근거 승인'));
    assert.equal(h.requests.filter(r => r.method === 'post').length, 0);
  });
}

for (const [checkState, sourceType, regions, boxesExpected] of [
  ['OCR_MATCHED', 'IMAGE', [[0.1, 0.2, 0.4, 0.23]], 1],
  ['TEXT_MATCHED', 'TEXT', [[0.1, 0.2, 0.4, 0.23]], 1],
  ['OCR_NUMBERS', 'IMAGE', [], 0],
  ['OCR_MISMATCH', 'IMAGE', [[0.4, 0.2, 0.1, 0.23], [0.1, 0.2, 1.1, 0.23]], 0],
  ['OCR_FAILED', 'IMAGE', [[0.1, 0.2, 0.4, 0.23]], 0],
  ['IMAGE_ONLY', 'IMAGE', [[0.1, 0.2, 0.4, 0.23]], 0],
]) {
  test(`${checkState}의 ${boxesExpected ? '완전 대조' : '없는·무효'} 위치에는 유사 위치 안내를 만들지 않는다`, async () => {
    const h = harness(components.DocAnalysis, {}, { id: '401', me: consultant });
    h.reply('/analyses/401', {
      brief: run({ materialId: 21, siteId: 7, siteName: site.name, title: '합성 문서', pagesDone: 1, pagesFailed: 0 }),
      candidates: [{ ordinal: 0, indicatorId: 10, page: 1, quote: '환경 관련 전략을 승인했습니다', statementKind: 'DOCUMENTED',
        source: sourceType, checkState, reviewNotes: [], measurements: [], ranges: [], regions, dismissed: false }],
      indicators: [{ id: 10, name: '합성 지표', inputType: 'text', siteScoped: true }],
      pages: [{ page: 1, kind: sourceType === 'IMAGE' ? 'SCAN' : 'TEXT', ai: 'DONE', ocr: 'DONE' }], units: [],
    });
    await h.settle();
    assert.ok(!text(h.tree).includes('비슷한 원문 위치를 표시했습니다'));
    const boxes = nodes(h.tree).filter(n => n.type === 'span' && /^box(?: |$)/.test(n.props.className ?? ''));
    assert.equal(boxes.length, boxesExpected);
    assert.equal(nodes(h.tree).some(n => n.type === 'button' && text(n) === '공시 근거 승인'), ['OCR_MATCHED', 'TEXT_MATCHED'].includes(checkState));
    assert.equal(h.requests.filter(r => r.method === 'post').length, 0);
  });
}

test('컨설턴트는 원문 후보를 확인한 뒤 승인하고 서버의 승인 상태를 다시 읽는다', async () => {
  const h = harness(components.DocAnalysis, {}, { id: '401', me: consultant });
  const c = { ordinal: 0, indicatorId: 10, page: 1, quote: '복원 조치를 실시했다', statementKind: 'DOCUMENTED',
    source: 'TEXT', checkState: 'TEXT_MATCHED', reviewNotes: [], measurements: [], ranges: [], regions: [], dismissed: false };
  const response = candidate => ({
    brief: run({ materialId: 21, siteId: 7, siteName: site.name, title: '합성 문서', pagesDone: 2, pagesFailed: 0 }),
    candidates: [candidate], indicators: [{ id: 10, name: '합성 지표', inputType: 'text', siteScoped: true }],
    pages: [{ page: 1, kind: 'TEXT', ai: 'DONE', ocr: 'NONE' }], units: [],
  });
  h.reply('/analyses/401', response(c)); await h.settle();
  assert.ok(!text(h.tree).includes('근거 채우기'));
  h.button('공시 근거 승인').props.onClick();
  assert.equal(h.requests.filter(r => r.method === 'post').length, 0);
  const modal = harness(h.modal.type, h.modal.props, { me: consultant });
  assert.match(text(modal.tree), /과거 판 분석\.pdf\s+1\s*쪽/);
  const saving = modal.button('근거 승인').props.onClick();
  const path = '/analyses/401/candidates/0/approve';
  assert.deepEqual(modal.requests.map(r => [r.method, r.path, r.body]), [['post', path, undefined]]);
  h.render();
  modal.reply(path, undefined); await saving;
  h.reply('/analyses/401', response({ ...c, approvedAt: '2026-11-13T01:00:00Z' })); await h.settle();
  assert.ok(text(h.tree).includes('공시 근거로 승인됨'));
  assert.ok(!nodes(h.tree).some(n => n.type === 'button' && text(n) === '공시 근거 승인'));
});
