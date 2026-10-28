// 개발용 합성 자료 전용. 실제 HTTP 요청을 만들기 전 mock 가드를 확인한다.
import { useState } from 'react';
import { createRoot } from 'react-dom/client';
import { api, diagnosisApi, siteBody, USE_MOCK, type Assessment, type SiteDetail } from '../src/lib/api';
import { mockDiagnosisIssues } from '../src/lib/mockDiagnosisIssues';
import { DiagnosisIssues } from '../src/pages/DiagnosisIssues';
import '../src/styles/global.css';
import '../src/styles/diagnosis.css';

const SITE_KEY = 'terre.test.diagnosis-browser.site';
const original = '합성 공정';
export function Fixture({ initial }: { initial: Assessment | undefined }) {
  const [assessment, setAssessment] = useState(initial);
  const [issues, setIssues] = useState<unknown>(initial?.issues);
  const [working, setWorking] = useState(false);
  const [notice, setNotice] = useState('합성 자료 전용입니다. 실제 API 검증이 아닙니다.');
  const id = () => Number(sessionStorage.getItem(SITE_KEY));
  const load = async () => {
    const latest = await diagnosisApi.latest(id());
    setAssessment(latest);
    setIssues(latest?.issues);
  };
  const action = async (work: () => Promise<void>) => {
    setWorking(true);
    setNotice('mock 요청을 처리하는 중입니다.');
    try { await work(); setNotice('mock 저장값을 조회했습니다.'); }
    catch (error) { setNotice(error instanceof Error ? error.message : String(error)); }
    finally { setWorking(false); }
  };
  const seed = async () => {
    const site = await api.post<SiteDetail>('/sites', {
      name: '83번 합성 검사', industryCode: '20111', energySource: null, lat: 34.94, lng: 127.5,
      areaHa: null, boundary: null, activityNote: null, processText: original, scaleText: '33.058 ㎡', materialText: '합성 원료',
    });
    sessionStorage.setItem(SITE_KEY, String(site.id));
    await diagnosisApi.run(site.id);
    await load();
  };
  const change = async (processText: string) => {
    const site = await api.get<SiteDetail>(`/sites/${id()}`);
    await api.put(`/sites/${id()}`, siteBody(site, { processText }));
    await load();
  };
  return (
    <main className="diagnosis" style={{ maxWidth: 600, margin: '24px auto', padding: 16 }}>
      <h1>확인 우선 그룹 수동 검사</h1>
      <p>개발 mock · 합성 자료 · 완성본 91e082f 표시 회귀. 실제 HTTP 연결은 QA120에서 확인합니다.</p>
      <div className="dg-scale-actions">
        <button className="mini" disabled={working} onClick={() => void action(seed)}>합성 사업장·진단 만들기</button>
        <button className="mini" disabled={working || !assessment} onClick={() => void action(load)}>다시 조회</button>
        <button className="mini" disabled={working || !assessment} onClick={() => void action(() => change('변경된 합성 공정'))}>입력 변경</button>
        <button className="mini" disabled={working || !assessment} onClick={() => void action(() => change(original))}>원래 입력 복원</button>
        <button className="mini" disabled={working || !assessment} onClick={() => void action(async () => { await diagnosisApi.run(id()); await load(); })}>새 진단</button>
      </div>
      <p role="status">{notice} 진단: {assessment?.id ?? '없음'} · {assessment ? assessment.stale ? '과거 결과' : '현재 결과' : '진단 전'}</p>
      <div className="dg-scale-actions">
        <button className="mini" onClick={() => setIssues([
          { name: '기본 신뢰도 · 누락', group: 'FIRST', locked: false, evidence: ['완성본의 기본값 표시'] },
          { name: '기본 신뢰도 · null', group: 'CHECK', locked: false, verification: null, evidence: [] },
          { name: '숨겨야 하는 해당 없음', group: 'NOT_RELEVANT', locked: false },
          { name: '숨겨야 하는 해당 없음 잠금', group: 'NOT_RELEVANT', locked: true },
        ])}>완성본 기본값 보기</button>
        <button className="mini" onClick={() => setIssues([
          { name: '그룹 없는 예전 이슈 A', group: null, locked: false },
          { name: '그룹 없는 예전 이슈 B', locked: false },
          { name: '그룹 없는 잠금 이름', group: null, locked: true },
        ])}>그룹 없는 예전 응답</button>
        <button className="mini" onClick={() => setIssues(undefined)}>이슈 결과 누락</button>
        <button className="mini" onClick={() => setIssues([])}>이슈 없음</button>
        <button className="mini" onClick={() => setIssues([
          ...mockDiagnosisIssues(),
          { name: '검증된 근거 합성 예시', group: 'CHECK', locked: false, verification: 'VERIFIED', noLocation: false, evidence: ['검증 상태 표시 시험입니다.'] },
          { name: '새 분류·신뢰도 누락 예시', group: 'FUTURE', locked: false, evidence: [] },
          { name: '해당 없음 예시', group: 'NOT_RELEVANT', locked: false, pressureLevel: 'NA', verification: 'PREDICTED', noLocation: false },
          { name: 'DOM에 나오면 안 되는 잠금 이름', group: 'FIRST', locked: true, evidence: ['DOM에 나오면 안 되는 잠금 근거'] },
          null,
        ])}>특수 응답 보기</button>
      </div>
      <DiagnosisIssues issues={issues} />
      {assessment && <a className="linkbtn" href={`/diagnosis?site=${id()}`}>실제 진단 화면 열기</a>}
    </main>
  );
}

async function start() {
  const root = document.getElementById('root')!;
  if (!import.meta.env.DEV || import.meta.env.VITE_MOCK_API !== 'true' || !USE_MOCK) {
    root.textContent = '중단: VITE_MOCK_API=true인 개발 서버에서만 실행할 수 있습니다.';
    return;
  }
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
  const id = Number(sessionStorage.getItem(SITE_KEY));
  const initial = id ? await diagnosisApi.latest(id) : undefined;
  createRoot(root).render(<Fixture initial={initial} />);
}
void start();
