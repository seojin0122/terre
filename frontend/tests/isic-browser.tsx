// 명시적으로 켠 localhost 합성 시험 서버에서만 실행한다. 공유/배포 API에서 사용하지 않는다.
import { useState } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { api, industryOf, siteBody, USE_MOCK, type IndustryHit, type SiteDetail } from '../src/lib/api';
import { IndustryPicker } from '../src/analysis/site/IndustryPicker';
import { SiteModal } from '../src/analysis/site/SiteForm';
import { DiagnosisActivity } from '../src/pages/DiagnosisActivity';
import '../src/styles/global.css';
import '../src/styles/map.css';
import '../src/styles/diagnosis.css';

const KEY = 'terre.test.isic.site';
export function Fixture() {
  const [email, setEmail] = useState(USE_MOCK ? 'corp@terre.dev' : '');
  const [password, setPassword] = useState('');
  const [selected, setSelected] = useState<IndustryHit | null>(null);
  const [energy, setEnergy] = useState<string | null>(null);
  const [site, setSite] = useState<SiteDetail | null>(null);
  const [revision, setRevision] = useState(0);
  const [modal, setModal] = useState(false);
  const [notice, setNotice] = useState('시험 계정 로그인 후 업종을 검색하고 합성 사업장을 만드세요.');
  const load = async () => {
    const id = Number(sessionStorage.getItem(KEY));
    if (!id) throw new Error('먼저 합성 사업장을 만들어 주세요.');
    setSite(await api.get<SiteDetail>(`/sites/${id}`));
    setRevision(value => value + 1);
  };
  const action = async (work: () => Promise<void>, success: string) => {
    try { await work(); setNotice(success); }
    catch (error) { setNotice(error instanceof Error ? error.message : String(error)); }
  };
  const create = async () => {
    if (!selected) throw new Error('업종을 먼저 골라 주세요.');
    const created = await api.post<SiteDetail>('/sites', {
      name: '123 합성 ISIC 검사', industryCode: selected.code, energySource: energy,
      lat: 37.5, lng: 127, areaHa: 12.34,
      boundary: { type: 'Polygon', coordinates: [[[127, 37.5], [127.001, 37.5], [127.001, 37.501], [127, 37.5]]] },
      activityNote: '합성 활동', processText: '합성 공정', scaleText: '33.058 ㎡', materialText: '합성 원료',
    });
    sessionStorage.setItem(KEY, String(created.id));
    await load();
  };
  return <main className="diagnosis" style={{ maxWidth: 1000, margin: '24px auto', padding: 16 }}>
    <h1>사업장 ISIC 재진입 검사</h1>
    <p>{USE_MOCK ? '개발 mock' : '격리 HTTP API'} · 합성 자료 전용. 실제 SiteModal·DiagnosisActivity를 사용합니다.</p>
    <form onSubmit={event => { event.preventDefault(); void action(async () => { await api.post('/auth/login', { email, password }); }, '로그인했습니다.'); }}>
      <label>시험 이메일 <input className="inp" aria-label="시험 이메일" value={email} onChange={event => setEmail(event.target.value)} /></label>
      <label>시험 비밀번호 <input type="password" className="inp" aria-label="시험 비밀번호" value={password} onChange={event => setPassword(event.target.value)} /></label>
      <button className="mini" type="submit">시험 계정 로그인</button>
    </form>
    <section className="dg-card dg-result" aria-label="합성 사업장 생성">
      <IndustryPicker id="fixtureIndustry" value={selected} onChange={setSelected} energy={energy} onEnergy={setEnergy} />
      <button type="button" className="mini" disabled={!selected} onClick={() => void action(create, '등록하고 상세를 재조회했습니다.')}>선택한 업종으로 합성 사업장 등록</button>
    </section>
    <div className="dg-scale-actions">
      <button type="button" className="mini" onClick={() => void action(load, '사업장 상세를 재조회했습니다.')}>저장값 재조회</button>
      <button type="button" className="mini" disabled={!site} onClick={() => setModal(true)}>실제 사업장 수정 열기</button>
    </div>
    <p role="status">{notice}</p>
    {site && <>
      <DiagnosisActivity key={`${site.id}:${revision}`} site={site} open hasResult={false}
        onStart={() => setNotice('저장하고 진단하는 중입니다.')}
        onDone={error => { void action(load, error ?? '저장하고 진단한 뒤 재조회했습니다.'); }} />
      <pre style={{ whiteSpace: 'pre-wrap' }} aria-label="재조회 값과 저장 요청">{JSON.stringify({
        industry: industryOf(site), request: siteBody(site),
      }, null, 2)}</pre>
    </>}
    {modal && site && <SiteModal site={site} onClose={() => setModal(false)}
      onSaved={() => { setModal(false); void action(load, '수정하고 재조회했습니다.'); }} />}
  </main>;
}

const root = document.getElementById('root')!;
if (!import.meta.env.DEV || import.meta.env.VITE_ISIC_SYNTHETIC_TEST !== 'true' || location.hostname !== '127.0.0.1') {
  root.textContent = '중단: 명시적으로 켠 127.0.0.1 합성 시험 서버에서만 사용할 수 있습니다.';
} else {
  // 개발 중 fixture 모듈이 교체돼도 같은 DOM에 React root를 중복 생성하지 않는다.
  const appRoot = (import.meta.hot?.data.isicRoot as Root | undefined) ?? createRoot(root);
  if (import.meta.hot) import.meta.hot.data.isicRoot = appRoot;
  appRoot.render(<Fixture />);
}
