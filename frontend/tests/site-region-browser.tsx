// 실제 App·지도·MapProvider를 사용하는 개발 전용 합성 fixture. 운영 build entry에는 포함하지 않는다.
import { useSyncExternalStore } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter } from 'react-router';
import { App } from '../src/App';
import { api, ApiError, USE_MOCK, type Site, type SiteBody, type SiteDetail } from '../src/lib/api';
import { AuthProvider } from '../src/lib/auth';
import '../src/styles/global.css';

const EVENT = 'terre:test:site-region-browser';
const controls = { holdNearby: true, holdRegionA: false, failRegion: false, failSpecies: false, revision: 0 };
const calls: { path: string; status: '대기' | '완료' | '실패'; release?: () => void }[] = [];
let regionA: string | null = null;
const notify = () => { controls.revision++; window.dispatchEvent(new Event(EVENT)); };
const snapshot = () => JSON.stringify(controls);
const subscribe = (listener: () => void) => {
  window.addEventListener(EVENT, listener);
  return () => window.removeEventListener(EVENT, listener);
};

function release(filter: (path: string) => boolean) {
  for (const row of calls) if (row.status === '대기' && filter(row.path)) row.release?.();
}

export function Controls() {
  const state = JSON.parse(useSyncExternalStore(subscribe, snapshot)) as typeof controls;
  return (
    <details open style={{ position: 'fixed', zIndex: 100000, left: 8, bottom: 8, width: 400, maxHeight: '46vh',
      overflow: 'auto', padding: 12, border: '2px solid #7c3aed', borderRadius: 8, background: '#fff', boxShadow: '0 4px 18px #0003' }}>
      <summary><b>사업장·지역 연결 합성 검사</b></summary>
      <p style={{ margin: '8px 0' }}>실제 화면 + 개발용 mock. 사업장 A/B를 선택해 지도와 지역 카드가 먼저 바뀌는지 확인합니다.</p>
      <label style={{ display: 'block' }}><input type="checkbox" checked={state.holdNearby}
        onChange={event => { controls.holdNearby = event.target.checked; notify(); }} /> 주변 집계 응답 보류</label>
      <button type="button" onClick={() => release(path => /\/sites\/\d+\/nearby$/.test(path))}>대기 중 주변 집계 응답 보내기</button>
      <label style={{ display: 'block', marginTop: 8 }}><input type="checkbox" checked={state.holdRegionA}
        onChange={event => { controls.holdRegionA = event.target.checked; notify(); }} /> 사업장 A의 지역·종 응답 보류</label>
      <button type="button" onClick={() => release(path => !!regionA && (path === `/regions/${regionA}` || path === `/regions/species?codes=${regionA}`))}>대기 중 A 지역·종 응답 보내기</button>
      <label style={{ display: 'block', marginTop: 8 }}><input type="checkbox" checked={state.failRegion}
        onChange={event => { controls.failRegion = event.target.checked; notify(); }} /> 다음 지역 상세 요청 실패</label>
      <label style={{ display: 'block' }}><input type="checkbox" checked={state.failSpecies}
        onChange={event => { controls.failSpecies = event.target.checked; notify(); }} /> 다음 종 카드 요청 실패</label>
      <p role="status" style={{ margin: '8px 0' }}>대기 요청 {calls.filter(row => row.status === '대기').length}건</p>
      <ol style={{ margin: 0, paddingLeft: 20, fontSize: 11 }}>
        {calls.slice(-14).map((row, index) => <li key={index}>{row.status}: {row.path}</li>)}
      </ol>
    </details>
  );
}

async function start() {
  const root = document.getElementById('root')!;
  // 이 조건 이전에는 로그인·조회·저장·API 래핑을 수행하지 않는다.
  if (!import.meta.env.DEV || import.meta.env.VITE_MOCK_API !== 'true' || !USE_MOCK) {
    root.textContent = '중단: VITE_MOCK_API=true인 개발 서버에서만 실행할 수 있습니다.';
    return;
  }
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
  const rows = await api.get<Site[]>('/sites');
  const create = async (name: string, lat: number, lng: number) => {
    const existing = rows.find(site => site.name === name);
    if (existing) return existing;
    const body: SiteBody = { name, lat, lng, industryCode: '20111', energySource: null, areaHa: 1,
      activityNote: '사업장 선택·지역 연결의 합성 검사', boundary: null, processText: null, scaleText: null, materialText: null };
    return api.post<SiteDetail>('/sites', body);
  };
  const a = await create('합성 선택연결 A', 34.94, 127.52);
  const b = await create('합성 선택연결 B', 38.15, 128.3);
  regionA = a.regionCode;

  const originalGet = api.get;
  api.get = async <T,>(path: string): Promise<T> => {
    const nearby = /\/sites\/\d+\/nearby$/.test(path);
    const region = /^\/regions\/\d+$/.test(path);
    const species = path.startsWith('/regions/species?');
    if (!nearby && !region && !species) return originalGet<T>(path);
    const row: typeof calls[number] = { path, status: '대기' };
    calls.push(row); notify();
    try {
      if ((region && controls.failRegion) || (species && controls.failSpecies)) {
        if (region) controls.failRegion = false;
        if (species) controls.failSpecies = false;
        throw new ApiError(503, '합성 검사: 이 요청만 실패했습니다.');
      }
      const hold = nearby && controls.holdNearby || controls.holdRegionA
        && (path === `/regions/${regionA}` || path === `/regions/species?codes=${regionA}`);
      if (hold) await new Promise<void>(resolve => { row.release = () => { row.release = undefined; resolve(); }; });
      const result = await originalGet<T>(path);
      row.status = '완료'; notify();
      return result;
    } catch (error) {
      row.status = '실패'; notify();
      throw error;
    }
  };

  const initial = new URLSearchParams(window.location.search).get('initial');
  const selected = initial === 'A' ? a : initial === 'B' ? b : null;
  const path = selected ? `/map?site=${selected.id}&org=${selected.orgId}` : '/map';
  createRoot(document.getElementById('fixture-controls')!).render(<Controls />);
  createRoot(root).render(
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider><App /></AuthProvider>
    </MemoryRouter>,
  );
}

void start().catch(error => { document.getElementById('root')!.textContent = `합성 검사 초기화 실패: ${error instanceof Error ? error.message : String(error)}`; });
