import { useState } from 'react';
import type { ActionPreparation, PreparationRow } from '../lib/actionPanel';
import { preparationStatus } from '../lib/actionPanel';

const STATUS = { FULFILLED: '충족', EXPLAINED: '설명 완료', OPEN: '미충족' };
const SOURCE = { SECURED: 'Terre 데이터·분석', OBTAINABLE: '실행 프로젝트·모니터링', CORP_INPUT: '기업이 직접 입력' };
const CLASS = { SECURED: '확보완료', OBTAINABLE: '확보가능', CORP_INPUT: '기업입력' };
const INPUT: Record<string, string> = { text: '글 입력', number: '숫자 입력', file: '근거 파일', map: '지도·위치 정보' };
const CATEGORIES = [['corp', '직접 입력'], ['map', '위치·진단 자료'], ['monitor', '현장·모니터링'], ['other', '준비 경로 확인']] as const;
const categoryOf = (row: PreparationRow) => row.rule === 'corp' ? 'corp' : ['map', 'diag', 'site'].includes(row.rule) ? 'map' : row.rule === 'monitor' ? 'monitor' : 'other';

/** 활동별 근거 매핑을 새로 만들지 않고, 공시 대조표의 MVP 준비 범위를 보여 준다. */
export function PreparationGuide({ report, siteId, onOpenEvidence }: { report: ActionPreparation; siteId: number; onOpenEvidence?: (row: PreparationRow) => void }) {
  const [all, setAll] = useState(false);
  const [category, setCategory] = useState('all');
  const [visible, setVisible] = useState(6);
  const items = report.indicators.filter(row => row.mvpScope?.trim().startsWith('MVP'));
  const withStatus = items.map(row => ({ row, status: preparationStatus(row, siteId), category: categoryOf(row) }));
  const missing = withStatus.filter(x => x.status === 'OPEN').length;
  const unknown = withStatus.filter(x => x.status == null).length;
  const statusItems = all ? withStatus : withStatus.filter(x => x.status === 'OPEN' || x.status == null);
  const filtered = category === 'all' ? statusItems : statusItems.filter(x => x.category === category);
  return <section className="action-preparation" aria-label="공시 자료 준비하기">
    <h3>공시 자료 준비하기</h3>
    <p>활동을 골라도 근거는 따로 채워야 합니다.</p>
    <p>{report.framework} 기본 준비 범위 / 미충족 {missing}개{unknown ? `, 상태 확인 ${unknown}개` : ''}</p>
    {!items.length ? <p className="empty-note">지금 공시 기준에는 기본으로 준비할 항목이 없습니다.</p> : <>
      <div className="action-buttons" role="group" aria-label="자료 준비 상태">
        <button type="button" className="mini" aria-pressed={!all} onClick={() => { setAll(false); setVisible(6); }}>미충족·상태 확인 {missing + unknown}</button>
        <button type="button" className="mini" aria-pressed={all} onClick={() => { setAll(true); setVisible(6); }}>전체 {items.length}</button>
      </div>
      <div className="action-buttons" role="group" aria-label="자료 준비 경로">
        {[['all', '모든 경로'], ...CATEGORIES.filter(([code]) => code !== 'other' || withStatus.some(x => x.category === 'other'))].map(([code, name]) =>
          <button type="button" key={code} className="mini" aria-pressed={category === code} onClick={() => { setCategory(code); setVisible(6); }}>{name}</button>)}
      </div>
      <p aria-live="polite">준비 항목 {filtered.length}개</p>
      {!filtered.length && <div className="empty-note">해당하는 준비 항목이 없습니다. <button type="button" className="linkbtn" onClick={() => { setAll(true); setCategory('all'); setVisible(6); }}>전체 준비 항목 보기</button></div>}
      <ul className="action-preparation-list">{filtered.slice(0, visible).map(({ row, status }) => <li key={row.indicatorId}>
        <div className="action-card-head"><b>{row.disclosureCode || '공시 번호 확인 필요'}</b><span>{status ? STATUS[status] : '상태 확인 필요'}</span></div>
        <h4>{row.name}</h4>
        <p>{row.siteScoped ? `선택 사업장: ${row.sites.find(s => s.siteId === siteId)?.siteName ?? '선택한 사업장'} / 기업 전체: ${STATUS[row.status]}` : row.rule === 'corp' ? '기업 공통' : '기업 전체'}</p>
        <dl><div><dt>무엇을 준비하나요?</dt><dd>{row.guide?.trim() || row.hint?.trim() || '작성 안내가 없습니다.'}</dd></div>
          <div><dt>어디서 얻나요?</dt><dd>{row.supplyChannel?.trim() || SOURCE[row.state]}</dd></div>
          <div><dt>형식</dt><dd>{row.inputType ? INPUT[row.inputType] ?? row.inputType : '정해진 형식 없음'}</dd></div></dl>
        <p className="hint">근거 분류: {CLASS[row.state]}</p>
        {onOpenEvidence && <button type="button" className="mini" onClick={() => onOpenEvidence(row)} aria-label={`${row.name} 해당 근거 열기`}>해당 근거 열기</button>}
      </li>)}</ul>
      {filtered.length > visible && <button type="button" className="btn" onClick={() => setVisible(n => n + 6)}>{Math.min(6, filtered.length - visible)}개 더 보기</button>}
    </>}
  </section>;
}
