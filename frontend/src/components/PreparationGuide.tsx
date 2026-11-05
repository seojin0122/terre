import { useId, useState } from 'react';
import type { ActionPreparation as ReportSummary, PreparationRow as IndicatorRow } from '../lib/actionPanel';
type EvStatus = 'FULFILLED' | 'EXPLAINED' | 'OPEN';
const EV_NAME = { SECURED: '확보완료', OBTAINABLE: '확보가능', CORP_INPUT: '기업입력' };
const EV_SOURCE = { SECURED: 'Terre 데이터·분석', OBTAINABLE: '실행 프로젝트·모니터링', CORP_INPUT: '기업이 직접 입력' };
const STATUS_NAME = { FULFILLED: '충족', EXPLAINED: '설명 완료', OPEN: '미충족' };
const fwShort = (code: string) => code === 'GRI101' ? 'GRI 101' : code;
import '../styles/preparation-reference.css';

interface PreparationGuideProps {
  report: ReportSummary;
  siteId: number;
  onOpenEvidence?: (row: IndicatorRow) => void;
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
  const titleId = useId();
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

  return <section className="preparation-guide" aria-labelledby={titleId}>
    <header className="preparation-heading">
      <div><span className="preparation-framework">{fwShort(report.framework)} · 기본 준비 범위</span>
        <h2 id={titleId}>공시 자료 준비하기</h2></div>
      <span className="preparation-total">미충족 {missing}개{unknown > 0 ? ` · 상태 확인 ${unknown}개` : ''}</span>
    </header>
    <p className="preparation-intro">활동을 골라도 근거는 따로 채워야 합니다.</p>

    {items.length === 0 ? <p className="preparation-empty">지금 공시 기준에는 기본으로 준비할 항목이 없습니다.</p> : <>
      <div className="preparation-filters" role="group" aria-label="자료 준비 상태">
        <button type="button" className={status === 'open' ? 'is-active' : ''} aria-pressed={status === 'open'} onClick={() => changeStatus('open')}>
          미충족{unknown > 0 ? '·상태 확인' : ''} {missing + unknown}</button>
        <button type="button" className={status === 'all' ? 'is-active' : ''} aria-pressed={status === 'all'} onClick={() => changeStatus('all')}>전체 {items.length}</button>
      </div>
      <div className="preparation-categories" role="group" aria-label="자료 준비 경로">
        <button type="button" className={category === 'all' ? 'is-active' : ''} aria-pressed={category === 'all'} onClick={() => changeCategory('all')}>모든 경로 {statusItems.length}</button>
        {CATEGORIES.filter(c => c.code !== 'other' || withStatus.some(item => item.category === 'other')).map(c => (
          <button type="button" key={c.code} className={category === c.code ? 'is-active' : ''} aria-pressed={category === c.code}
            onClick={() => changeCategory(c.code)}>{c.name} {statusItems.filter(item => item.category === c.code).length}</button>
        ))}
      </div>
      <p className="preparation-result" aria-live="polite">{status === 'all' ? '모든 준비 상태' : unknown > 0 ? '미충족·상태 확인 필요' : '미충족'} · {category === 'all' ? '모든 준비 경로' : CATEGORIES.find(c => c.code === category)?.name} · {filtered.length}개</p>

      {filtered.length === 0 ? <div className="preparation-empty">
        <p>{category !== 'all' ? '이 준비 경로에 해당하는 항목이 없습니다.' : '미충족이거나 확인이 필요한 항목이 없습니다.'}</p>
        <button type="button" className="mini" onClick={() => { changeStatus('all'); changeCategory('all'); }}>전체 준비 항목 보기</button>
      </div> : <ul className="preparation-list">{filtered.slice(0, visible).map(({ row, status: itemStatus }) => {
        const site = row.sites.find(s => s.siteId === siteId);
        const scope = row.siteScoped ? site?.siteName ?? '선택한 사업장' : row.rule === 'corp' ? '기업 공통' : '기업 전체';
        return <li key={row.indicatorId}>
          <article className="preparation-item">
            <div className="preparation-item-top"><span className="preparation-disclosure">{fwShort(report.framework)} · {row.disclosureCode?.trim() || '공시 번호 확인 필요'}</span>
              <span className={`preparation-status preparation-status--${itemStatus?.toLowerCase() ?? 'unknown'}`}>{itemStatus ? STATUS_NAME[itemStatus] : '상태 확인 필요'}</span></div>
            <h3>{row.name}</h3>
            <p className="preparation-item-scope">{row.siteScoped ? '선택 사업장 · ' : ''}{scope}
              {row.siteScoped && <span>기업 전체: {STATUS_NAME[row.status]}</span>}</p>
            <dl>
              <div><dt>무엇을 준비하나요?</dt><dd>{row.guide?.trim() || row.hint?.trim() || '작성 안내가 없습니다.'}</dd></div>
              <div><dt>어디서 얻나요?</dt><dd>{row.supplyChannel?.trim() || EV_SOURCE[row.state]}</dd></div>
              <div><dt>형식</dt><dd>{row.inputType ? INPUT_NAMES[row.inputType] ?? row.inputType : '정해진 형식 없음'}</dd></div>
            </dl>
            <footer><span>근거 분류 · {EV_NAME[row.state]}</span>
              {onOpenEvidence && <button type="button" className="mini" onClick={() => onOpenEvidence(row)} aria-label={`${row.name} 해당 근거 열기`}>해당 근거 열기</button>}</footer>
          </article>
        </li>;
      })}</ul>}
      {filtered.length > visible && <button type="button" className="preparation-more" onClick={() => setVisible(n => n + PAGE_SIZE)}>
        {Math.min(PAGE_SIZE, filtered.length - visible)}개 더 보기 <span>· 남은 항목 {filtered.length - visible}개</span></button>}
    </>}
  </section>;
}
