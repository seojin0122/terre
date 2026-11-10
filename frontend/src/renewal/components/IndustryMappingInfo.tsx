import type { IndustryMapping } from '../lib/api';
import '../styles/industry-mapping.css';

export const MAPPING_STATUS: Record<IndustryMapping['status'], string> = {
  AUTO_MAPPED: '자동 연결',
  REQUIRES_ACTIVITY_DETAIL: '사업 활동 확인 필요',
  UNMAPPED: '연결 자료 없음',
};

/** 후보가 여러 개면 목록 전체를 보여 주고, 임의로 한 코드를 확정하지 않는다. */
export function IndustryMappingInfo({ mapping, compact = false, historical = false }: {
  mapping?: IndustryMapping | null; compact?: boolean; historical?: boolean;
}) {
  if (!mapping) return compact ? null : <p className="note">{historical ? '이 진단에는 국제 업종 연계 기록이 없습니다.' : 'ISIC Rev.5 연계 자료가 없습니다.'}</p>;
  const candidates = mapping.candidates;
  const status = MAPPING_STATUS[mapping.status];
  if (compact) return <span className="industry-mapping-compact">
    <small>{mapping.edition} · {status}</small>
    {candidates.map(c => <small key={c.code}>{c.code} · {c.title}</small>)}
  </span>;
  return <div className="industry-mapping" role="group" aria-label={`${historical ? '진단 당시 ' : ''}국제 업종 연결`}>
    <div className="lbl">{historical ? '진단 당시 국제 업종' : '국제 업종'} <small>{mapping.edition} · {status}</small></div>
    {candidates.length > 0 && <ul>{candidates.map(c => <li key={c.code}><b>{c.code}</b> · {c.title}</li>)}</ul>}
    {mapping.requiresActivityDetail && <p className="note">여러 국제 업종이 연결되어 있습니다. 최종 분류에는 실제 사업 활동 확인이 필요합니다.</p>}
    {mapping.status === 'UNMAPPED' && <p className="note">이 KSIC 업종에 연결된 국제 업종 자료가 없습니다.</p>}
    <details className="credit"><summary>연계 자료 출처: {mapping.provenance.label}</summary>
      <ul>{Object.entries(mapping.provenance.sources).sort(([a], [b]) => a.localeCompare(b)).map(([key, value]) => <li key={key}>{value}</li>)}</ul>
    </details>
  </div>;
}
