// 여러 화면이 같이 쓰는 작은 부품: 빈 화면 안내, 불러오는 중 표시, 유료 잠금 안내, 정렬되는 표 머리, 바닥글

import { useMemo, useState, type ReactNode } from 'react';
import { Link } from 'react-router';
import { getMeta, type Meta } from '../lib/api';
import { LockIcon, TABLE_NAME } from '../lib/format';
import { useUI } from '../lib/ui';
import { useLoad } from '../lib/useLoad';
import { PlanModal } from './Modals';

const ICONS: Record<string, ReactNode> = {
  site: <path d="M12 21s-6.5-6-6.5-11a6.5 6.5 0 0 1 13 0C18.5 15 12 21 12 21zM12 12.2a2.2 2.2 0 1 0 0-4.4 2.2 2.2 0 0 0 0 4.4z" />,
  file: <path d="M7 3h7l5 5v13H7zM14 3v5h5M10 13h6M10 17h6" />,
  chat: <path d="M4 5h16v11H9l-5 4zM8 9h8M8 12h5" />,
  check: <path d="M5 12.5l4.5 4.5L19 7.5" />,
  chart: <path d="M4 20V4M4 20h16M8 16v-5M12 16V8M16 16v-3" />,
};

/** 비어 있을 때: 왜 비었는지 + 다음에 할 일 */
export function Empty({ icon = 'check', title, desc, action }: { icon?: keyof typeof ICONS; title: string; desc?: ReactNode; action?: ReactNode }) {
  return (
    <div className="empty-state">
      <svg width="40" height="40" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round">{ICONS[icon]}</svg>
      <b>{title}</b>
      {desc && <p>{desc}</p>}
      {action && <div className="acts">{action}</div>}
    </div>
  );
}

/** 불러오는 중: 글자 대신 자리만 잡아 두어 화면이 덜 흔들린다 */
export function Loading({ cards = 2, error }: { cards?: number; error?: string | null }) {
  if (error) return <div className="page"><Empty icon="chat" title="자료를 불러오지 못했습니다" desc={error} action={<button className="ghost" onClick={() => location.reload()}>화면 새로고침</button>} /></div>;
  return (
    <div className="page" aria-busy="true" aria-label="불러오고 있습니다">
      <div className="sk sk-h" />
      <div className="grid2">{Array.from({ length: cards }, (_, i) => <div key={i} className="card"><div className="sk" /><div className="sk w70" /><div className="sk w40" /></div>)}</div>
    </div>
  );
}

export const Spinner = () => <span className="spin" aria-hidden="true" />;

/** 유료 이용 잠금 안내(기능명세 17행: 무료 화면에서는 잠금 표시만). 문구와 버튼을 어디서나 같게 쓴다 */
export function LockNote({ what, inline = false }: { what: string; inline?: boolean }) {
  const ui = useUI();
  return (
    <div className={`locknote ${inline ? 'inline' : ''}`}>
      <span><LockIcon /> {what} — 유료 이용에서 볼 수 있습니다</span>
      <button className="mini" onClick={() => ui.openModal(<PlanModal />)}>유료 이용 안내</button>
    </div>
  );
}

// 흐린 자리표시에 쓰는 가짜 줄. 진짜 값은 서버가 보내지 않으므로 모양만 비슷하게 만든다
const FAKE: Record<'issue' | 'action', { title: string; lines: string[] }> = {
  issue: { title: '○○ ○○ ○○', lines: ['연결된 압력: ○○○○ ○○○○ ○○ · ○○(○○·○) ○○ ○○', '압력 점수 ○ × 위치 점수 ○ = ○○',
    '위치: 반경 ○ km 안에 ○○○○ ○○○○ ○종 기록이 있습니다', '특히 확인할 위치: ○○·○○·○○ ○○'] },
  action: { title: '○○○ ○○ · ○○ ○○', lines: ['○○ ○○ ○○ 대응 · ○○ ○○', '완화 위계 ○○ · 난이도 ○○ · 기대효과 ○○',
    '○○○ ○○○ ○○○○ ○○ ○○○ ○○○○ ○○○ ○○', '생태계 · ○○·○○'] },
};

/**
 * 유료 내용 자리표시(기능명세 17행). 가린 자리를 비우지 않고 흐린 줄로 채워, 유료 이용이면 볼 수 있다는 걸 알린다.
 * 누르면 유료 이용 안내 창
 */
export function PaidBlur({ what, kind = 'issue', lines = 3, title = false }: { what: string; kind?: 'issue' | 'action'; lines?: number; title?: boolean }) {
  const ui = useUI();
  const f = FAKE[kind];
  return (
    <div className="paid-blur">
      <div className="pb-fake" aria-hidden="true">
        {title && <b>{f.title}</b>}
        {f.lines.slice(0, lines).map((t, n) => <span key={n}>{t}</span>)}
      </div>
      <button type="button" className="pb-over" onClick={() => ui.openModal(<PlanModal />)}>
        <LockIcon /> {what} · 유료 이용
      </button>
    </div>
  );
}

/** 표 정렬: 열 제목을 누르면 오름·내림 차례로 바뀐다. 값이 없는 줄은 늘 맨 아래 */
type Getter<T> = (row: T) => string | number | null | undefined;
export function useSort<T>(rows: T[], getters: Record<string, Getter<T>>, init: { key: string; dir: 1 | -1 }) {
  const [sort, setSort] = useState(init);
  const sorted = useMemo(() => {
    const g = getters[sort.key];
    if (!g) return rows;
    return [...rows].sort((a, b) => {
      const x = g(a), y = g(b);
      if (x == null && y == null) return 0;
      if (x == null) return 1;
      if (y == null) return -1;
      return (typeof x === 'number' && typeof y === 'number' ? x - y : String(x).localeCompare(String(y), 'ko')) * sort.dir;
    });
  }, [rows, sort]); // eslint-disable-line react-hooks/exhaustive-deps
  const th = (key: string, label: ReactNode, first: 1 | -1 = 1) => (
    <th aria-sort={sort.key === key ? (sort.dir === 1 ? 'ascending' : 'descending') : 'none'}>
      <button className="sort" onClick={() => setSort(s => ({ key, dir: s.key === key ? (s.dir === 1 ? -1 : 1) : first }))}>
        {label}<i aria-hidden="true">{sort.key === key ? (sort.dir === 1 ? '▲' : '▼') : '↕'}</i>
      </button>
    </th>
  );
  return { sorted, th };
}

/** 서비스 화면 바닥글: 데이터 출처 · 대조표 버전 · 고지 */
export function AppFooter() {
  const ui = useUI();
  const { data } = useLoad(getMeta);
  return (
    <footer className="app-foot">
      <div>
        <b>Terre</b>
        <button className="linkbtn" onClick={() => data && ui.openModal(<ServiceInfoModal m={data} />)}>서비스 정보</button>
        <button className="linkbtn" onClick={() => data && ui.openModal(<SourcesModal m={data} />)}>데이터 출처 {data ? `${data.sources.length}종` : ''}</button>
        <Link to="/terms">이용약관</Link>
        <Link to="/privacy"><b>개인정보 처리방침</b></Link>
      </div>
      <p>지도와 진단 결과는 공개 자료와 대조표로 산정한 업종 및 위치 기반 값(<b>Potential</b>)입니다. 공시에 사용하기 전에 담당 컨설턴트의 확인을 받으세요. 보호종의 분류 정보, 등급과 사진을 제공하며, 기업 담당자 화면에는 정확한 관측 좌표를 표시하지 않습니다.</p>
    </footer>
  );
}

/** 서비스 버전과 지금 계산에 쓰는 기준(대조표 버전, 분석 반경, 확인 우선 그룹 기준) */
function ServiceInfoModal({ m }: { m: Meta }) {
  const ui = useUI();
  return (
    <>
      <h3>서비스 정보</h3>
      <div className="src-list">
        <div className="src-row"><div><b>서비스 버전</b></div><div className="r"><span>v{__APP_VERSION__}</span></div></div>
        {m.tableVersions.map(t => (
          <div key={t.kind} className="src-row"><div><b>{TABLE_NAME[t.kind] ?? t.kind}</b><small>현재 적용된 대조표</small></div><div className="r"><span>{t.label}</span></div></div>
        ))}
        <div className="src-row"><div><b>분석 반경</b><small>기준 반경 안의 보호지역과 보호종 관측 기록을 집계합니다</small></div>
          <div className="r"><span>{m.analysis.radiiKm.join(' · ')} km</span><small>기준 {m.analysis.coreKm} km</small></div></div>
        {m.thresholds?.priority && <div className="src-row"><div><b>확인 우선 그룹 기준</b><small>압력 점수 × 위치 점수</small></div>
          <div className="r"><span>우선 확인 ≥ {m.thresholds.priority.firstMin} · 확인 ≥ {m.thresholds.priority.checkMin}</span>
            <small>위치 데이터 없음: 압력만으로 우선 확인 ≥ {m.thresholds.priority.noLocationFirstMin} · 확인 ≥ {m.thresholds.priority.noLocationCheckMin}</small></div></div>}
      </div>
      <div className="btns"><button className="primary" onClick={ui.closeModal}>닫기</button></div>
    </>
  );
}

function SourcesModal({ m }: { m: Meta }) {
  const ui = useUI();
  return (
    <>
      <h3>데이터 출처</h3>
      <p className="s">Terre에서 사용하는 공개 자료의 출처, 이용 조건과 기준일입니다.</p>
      <div className="src-list src-sources">
        {m.sources.map(s => (
          <div key={s.code} className="src-row">
            <div><b>{s.name}</b><small>{s.usedFor}</small></div>
            <div className="r"><span>{s.provider}</span><small>{s.license}{s.asOf && ` · ${s.asOf} 기준`}</small></div>
          </div>
        ))}
      </div>
      <div className="btns"><button className="primary" onClick={ui.closeModal}>닫기</button></div>
    </>
  );
}
