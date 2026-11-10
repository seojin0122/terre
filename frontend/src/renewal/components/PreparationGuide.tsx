import { useState } from 'react';
import type { EvStatus, IndicatorRow, ReportSummary } from '../lib/api';
import { STATUS_CSS, STATUS_NAME } from '../lib/format';
import '../styles/preparation.css';

interface PreparationGuideProps {
  report: ReportSummary;
  siteId: number;
  onOpenEvidence: (row: IndicatorRow) => void;
}

type Category = 'corp' | 'map' | 'monitor' | 'other';
type CategoryFilter = 'all' | Category;
const CATEGORIES: { code: Category; name: string }[] = [
  { code: 'corp', name: '직접 입력' },
  { code: 'map', name: '위치·진단 자료' },
  { code: 'monitor', name: '현장·모니터링' },
  { code: 'other', name: '준비 경로 확인' },
];
const INPUT_NAMES: Record<string, string> = {
  text: '글 입력', number: '숫자 입력', file: '근거 파일', map: '지도·위치 정보',
};
const PAGE_SIZE = 6;

function categoryOf(row: IndicatorRow): Category {
  if (row.rule === 'corp') return 'corp';
  if (['map', 'diag', 'site'].includes(row.rule)) return 'map';
  if (row.rule === 'monitor') return 'monitor';
  return 'other';
}

/** 사업장별 근거는 기업 집계 상태를 대신 쓰지 않는다. 상태가 없으면 확인 필요로 남긴다. */
function statusFor(row: IndicatorRow, siteId: number): EvStatus | null {
  return row.siteScoped ? row.sites.find(site => site.siteId === siteId)?.status ?? null : row.status;
}

/** 회사 공시 대조표의 공통 준비 안내. 활동과 근거항목 사이의 별도 매핑을 만들지 않는다. */
export function PreparationGuide(props: PreparationGuideProps) {
  return <PreparationGuideContent key={`${props.report.framework}:${props.siteId}`} {...props} />;
}

function PreparationGuideContent({ report, siteId, onOpenEvidence }: PreparationGuideProps) {
  const [status, setStatus] = useState<'open' | 'all'>('open');
  const [category, setCategory] = useState<CategoryFilter>('all');
  const [visible, setVisible] = useState(PAGE_SIZE);
  const items = report.indicators.filter(row => row.mvpScope?.trim().startsWith('MVP'));
  const withStatus = items.map(row => ({ row, status: statusFor(row, siteId), category: categoryOf(row) }));
  const missing = withStatus.filter(item => item.status === 'OPEN').length;
  const unknown = withStatus.filter(item => item.status == null).length;
  const statusItems = status === 'all' ? withStatus
    : withStatus.filter(item => item.status === 'OPEN' || item.status == null);
  const filtered = category === 'all' ? statusItems : statusItems.filter(item => item.category === category);
  const changeStatus = (next: 'open' | 'all') => { setStatus(next); setVisible(PAGE_SIZE); };
  const changeCategory = (next: CategoryFilter) => { setCategory(next); setVisible(PAGE_SIZE); };

  // 액션 화면 오른쪽 "준비 자료" 아래에 들어가므로 제목 · 공시 기준은 다시 쓰지 않는다. 항목은 한 줄씩, 누르면 보고서의 그 근거항목으로
  return <section className="preparation-guide" aria-label="공시 자료 준비하기">
    {items.length === 0 ? <p className="preparation-empty">현재 공시 기준에는 기본 준비 항목이 없습니다.</p> : <>
      <div className="prep-tools">
        <div className="seg" role="group" aria-label="자료 준비 상태">
          <button type="button" className={status === 'open' ? 'on' : ''} aria-pressed={status === 'open'} onClick={() => changeStatus('open')}>
            미충족{unknown > 0 ? ' / 확인 필요' : ''} {missing + unknown}개</button>
          <button type="button" className={status === 'all' ? 'on' : ''} aria-pressed={status === 'all'} onClick={() => changeStatus('all')}>전체 {items.length}개</button>
        </div>
        <select className="sel" aria-label="근거 확보 경로" value={category} onChange={e => changeCategory(e.target.value as CategoryFilter)}>
          <option value="all">확보 경로 전체</option>
          {CATEGORIES.filter(c => c.code !== 'other' || withStatus.some(item => item.category === 'other')).map(c => (
            <option key={c.code} value={c.code}>{c.name} ({statusItems.filter(item => item.category === c.code).length}개)</option>
          ))}
        </select>
      </div>

      {filtered.length === 0 ? <div className="preparation-empty">
        <p>{category !== 'all' ? '이 준비 경로에 해당하는 항목이 없습니다.' : '미충족이거나 확인이 필요한 항목이 없습니다.'}</p>
        <button type="button" className="mini" onClick={() => { changeStatus('all'); changeCategory('all'); }}>전체 준비 항목 보기</button>
      </div> : <ul className="preparation-list">{filtered.slice(0, visible).map(({ row, status: itemStatus }) => {
        const site = row.sites.find(s => s.siteId === siteId);
        const scope = row.siteScoped ? site?.siteName ?? '선택한 사업장' : row.rule === 'corp' ? '기업 공통' : '기업 전체';
        const form = row.inputType ? INPUT_NAMES[row.inputType] : null;
        const guide = row.guide?.trim() || row.hint?.trim();
        return <li key={row.indicatorId}>
          <button type="button" className="prep-row" onClick={() => onOpenEvidence(row)} aria-label={`${row.name} 근거 열기`}>
            <span className="pn"><b>{row.name}</b>
              <small>{[row.disclosureCode?.trim() || '공시 번호 확인 필요', form, scope].filter(Boolean).join(' / ')}</small>
              {row.siteScoped && <small>기업 전체 준비 상태: {STATUS_NAME[row.status]}</small>}
              {guide && <span className="pg">{guide}</span>}</span>
            <span className={`sd ${itemStatus ? STATUS_CSS[itemStatus] : 'open'}`}><i />{itemStatus ? STATUS_NAME[itemStatus] : '상태 확인 필요'}</span>
          </button>
        </li>;
      })}</ul>}
      {filtered.length > visible && <button type="button" className="preparation-more" onClick={() => setVisible(n => n + PAGE_SIZE)}>
        {Math.min(PAGE_SIZE, filtered.length - visible)}개 더 보기</button>}
    </>}
  </section>;
}
