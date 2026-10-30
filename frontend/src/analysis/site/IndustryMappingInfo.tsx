import type { IndustryMapping } from '../../lib/api';
import { mappingState, MAPPING_STATUS } from '../../lib/industryMapping';
import '../../styles/industry-mapping.css';

/** 현재 업종 조회와 진단 스냅샷은 별도로 전달한다. 과거에 없는 값을 현재 연결로 보충하지 않는다. */
export function IndustryMappingInfo({ mapping, compact = false, historical = false }: {
  mapping?: IndustryMapping | null; compact?: boolean; historical?: boolean;
}) {
  const state = mappingState(mapping);
  const heading = historical ? '진단 당시 국제 업종 연결' : '현재 국제 업종 연결';
  if (state !== 'ready' || !mapping) {
    const message = state === 'invalid' ? '국제 업종 연결 정보를 확인하지 못했습니다.'
      : historical ? '이 진단에는 국제 업종 연계 기록이 없습니다.' : 'ISIC Rev.5 연계 자료가 없습니다.';
    return compact ? <small>{message}</small> : <div className="industry-mapping" role="group" aria-label={heading}>
      <b>{heading}</b><p className="hint" role={state === 'invalid' ? 'status' : undefined}>{message}</p>
    </div>;
  }
  if (compact) return <span className="industry-mapping-compact">
    <small>{mapping.edition} / {MAPPING_STATUS[mapping.status]}</small>
    {mapping.candidates.map(c => <small key={c.code}>{c.code} — {c.title}</small>)}
  </span>;
  return <div className="industry-mapping" role="group" aria-label={heading}>
    <b>{heading}</b>
    <p className="hint">{mapping.edition} / {MAPPING_STATUS[mapping.status]}</p>
    {mapping.candidates.length > 0 && <ul>{mapping.candidates.map(c => <li key={c.code}><b>{c.code}</b> — {c.title}</li>)}</ul>}
    {mapping.requiresActivityDetail && <p className="hint">실제 사업활동을 확인한 뒤 최종 코드를 정합니다. 현재 후보는 모두 유지됩니다.</p>}
    {mapping.status === 'UNMAPPED' && <p className="hint">이 KSIC 업종에 연결된 국제 업종 자료가 없습니다.</p>}
    <details><summary>연계 자료 출처</summary>
      <p>적용 자료: {mapping.provenance.label} (버전 {mapping.provenance.versionId})</p>
      {Object.keys(mapping.provenance.sources).length > 0
        ? <ul>{Object.entries(mapping.provenance.sources).sort(([a], [b]) => a.localeCompare(b)).map(([key, value]) => <li key={key}>{value}</li>)}</ul>
        : <p className="hint">상세 출처 정보가 없습니다.</p>}
    </details>
    <p className="hint">ISIC Rev.5는 업종 분류 연결입니다. 잠재 압력은 기존 ISIC Rev.4와 ENCORE 근거를 사용합니다.</p>
  </div>;
}
