// 개발 서버의 합성 자료 전용 fixture. production build entry에는 포함하지 않는다.
import { useState, useSyncExternalStore } from 'react';
import { createRoot } from 'react-dom/client';
import { api, ApiError, diagnosisApi, USE_MOCK, type Assessment, type SiteBody, type SiteDetail } from '../src/lib/api';
import { DiagnosisActivity } from '../src/pages/DiagnosisActivity';
import '../src/styles/global.css';
import '../src/styles/diagnosis.css';

const ORIGINAL = '  연산 120만 톤  ';
const SITE_KEY = 'terre.test.scale-browser.site';
const EVENT = 'terre:test:scale-browser';
const controls = { putCalls: 0, runCalls: 0, failSave: false, failDiagnosis: false };
const notify = () => window.dispatchEvent(new Event(EVENT));
const snapshot = () => JSON.stringify(controls);
const subscribe = (listener: () => void) => {
  window.addEventListener(EVENT, listener);
  return () => window.removeEventListener(EVENT, listener);
};
const message = (error: unknown) => error instanceof Error ? error.message : String(error);

export function Fixture({ initialSite, initialAssessment }: { initialSite: SiteDetail | null; initialAssessment: Assessment | undefined }) {
  const [site, setSite] = useState(initialSite);
  const [saved, setSaved] = useState(initialSite);
  const [assessment, setAssessment] = useState(initialAssessment);
  const [revision, setRevision] = useState(0);
  const [notice, setNotice] = useState<string | null>(null);
  const counters = JSON.parse(useSyncExternalStore(subscribe, snapshot)) as typeof controls;

  const load = async (id: number, replaceForm: boolean) => {
    const detail = await api.get<SiteDetail>(`/sites/${id}`);
    const latest = await diagnosisApi.latest(id);
    setSaved(detail);
    setAssessment(latest);
    if (replaceForm) {
      setSite(detail);
      setRevision(value => value + 1);
    }
  };

  const seed = async () => {
    try {
      controls.failSave = false;
      controls.failDiagnosis = false;
      const body: SiteBody = {
        name: '규모 삭제·취소 합성 검사', industryCode: '20111', energySource: null,
        lat: 34.94, lng: 127.5, areaHa: 12.34, activityNote: '합성 활동 메모',
        processText: '합성 공정', scaleText: ORIGINAL, materialText: '합성 원료',
        boundary: { type: 'Polygon', coordinates: [[[127.5, 34.94], [127.501, 34.94], [127.501, 34.941], [127.5, 34.94]]] },
      };
      const created = await api.post<SiteDetail>('/sites', body);
      sessionStorage.setItem(SITE_KEY, String(created.id));
      await diagnosisApi.run(created.id);
      controls.putCalls = 0;
      controls.runCalls = 0;
      notify();
      await load(created.id, true);
      setNotice('합성 사업장과 최초 진단을 만들었습니다. 호출 횟수는 0부터 셉니다.');
    } catch (error) {
      setNotice(message(error));
    }
  };

  const done = (error: string | null) => {
    setNotice(error ?? '저장하고 진단을 마쳤습니다. 저장값을 다시 조회했습니다.');
    if (site) void load(site.id, true).catch(error => setNotice(message(error)));
  };

  return (
    <main style={{ maxWidth: 1080, margin: '24px auto', padding: 16 }}>
      <h1>사업 활동 규모 수동 회귀 검사</h1>
      <p>개발용 mock · 합성 자료 전용. 실제 DiagnosisActivity를 사용합니다. 새로고침해도 같은 합성 사업장을 조회합니다.</p>
      <p>원문(공백 포함): <code>{JSON.stringify(ORIGINAL)}</code></p>
      <div style={{ display: 'flex', gap: 12, flexWrap: 'wrap', alignItems: 'center', marginBottom: 16 }}>
        <button type="button" className="mini" onClick={() => void seed()}>합성 기존 기록 만들기</button>
        <button type="button" className="mini" disabled={!site} onClick={() => { if (site) void load(site.id, false).catch(error => setNotice(message(error))); }}>저장값만 재조회</button>
        <label><input type="checkbox" checked={counters.failSave} onChange={event => { controls.failSave = event.target.checked; notify(); }} /> 저장 실패 유도</label>
        <label><input type="checkbox" checked={counters.failDiagnosis} onChange={event => { controls.failDiagnosis = event.target.checked; notify(); }} /> 진단 실패 유도</label>
      </div>
      <p role="status">PUT 호출: {counters.putCalls} · 진단 실행 호출: {counters.runCalls}</p>
      {notice && <p role="status" className="notebox warn">{notice}</p>}
      <div style={{ display: 'grid', gridTemplateColumns: 'minmax(0, 3fr) minmax(0, 2fr)', gap: 20 }}>
        <section>
          {site ? <DiagnosisActivity key={`${site.id}:${revision}`} site={site} hasResult={!!assessment} open onStart={() => setNotice(null)} onDone={done} /> : <p>먼저 합성 기존 기록을 만들어 주세요.</p>}
        </section>
        <section aria-label="mock 저장값과 진단 상태">
          <h2>마지막 재조회 결과</h2>
          <pre style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', background: 'white', padding: 16 }}>
            {JSON.stringify(saved ? {
              id: saved.id, scaleText: saved.scaleText, processText: saved.processText, materialText: saved.materialText,
              areaHa: saved.areaHa, boundary: saved.boundary, industryCode: saved.industryCode, energySource: saved.energySource,
              activityNote: saved.activityNote, stale: assessment?.stale ?? null, diagnosedScaleText: assessment?.input.scaleText ?? null,
            } : null, null, 2)}
          </pre>
          <p>재조회 버튼은 입력 폼을 초기화하지 않습니다. 저장 성공 후에는 실제 화면과 같이 폼을 재조회 값으로 갱신합니다.</p>
          {site && <a className="linkbtn" href={`/diagnosis?site=${site.id}`}>같은 합성 사업장을 실제 진단 화면에서 열기</a>}
        </section>
      </div>
    </main>
  );
}

async function start() {
  const root = document.getElementById('root')!;
  // 이 조건을 통과하기 전에는 로그인/조회/생성 또는 API 래핑을 하지 않는다.
  if (!import.meta.env.DEV || import.meta.env.VITE_MOCK_API !== 'true' || !USE_MOCK) {
    root.textContent = '중단: VITE_MOCK_API=true인 개발 서버에서만 이 합성 검사를 실행할 수 있습니다.';
    return;
  }
  const originalPut = api.put;
  const originalRun = diagnosisApi.run;
  api.put = async <T,>(path: string, body?: unknown): Promise<T> => {
    controls.putCalls += 1;
    notify();
    if (controls.failSave) throw new ApiError(503, '합성 검사: 저장 실패');
    return originalPut<T>(path, body);
  };
  diagnosisApi.run = async (id: number) => {
    controls.runCalls += 1;
    notify();
    if (controls.failDiagnosis) throw new ApiError(503, '합성 검사: 진단 실패');
    return originalRun(id);
  };
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
  const id = Number(sessionStorage.getItem(SITE_KEY));
  const initialSite = id ? await api.get<SiteDetail>(`/sites/${id}`) : null;
  const initialAssessment = initialSite ? await diagnosisApi.latest(initialSite.id) : undefined;
  createRoot(root).render(<Fixture initialSite={initialSite} initialAssessment={initialAssessment} />);
}

void start().catch(error => { document.getElementById('root')!.textContent = `합성 검사 초기화 실패: ${message(error)}`; });
