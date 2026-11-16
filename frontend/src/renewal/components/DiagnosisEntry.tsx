import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import { useLocation, useNavigate } from 'react-router';
import { api, type AssessmentHistoryRow, type Site } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useUI } from '../lib/ui';
import { latestHistory, type DiagnosisEntryIntent } from '../lib/diagnosisEntry';
import { journeyUrl } from '../lib/journey';
import { displayDateTime } from '../lib/dateTime';

/** 사업장 버튼은 진단을 바로 실행하지 않고, 최신 이력 확인 또는 새 입력 절차를 연다. */
export function DiagnosisEntryButton({ site, className = 'primary', style, children }: {
  site: Site; className?: string; style?: CSSProperties; children?: ReactNode;
}) {
  const ui = useUI();
  const nav = useNavigate();
  const loc = useLocation();
  const { me } = useAuth();
  const [busy, setBusy] = useState(false);
  const pending = useRef(false);
  const sequence = useRef(0);
  useEffect(() => () => { sequence.current++; pending.current = false; }, [site.id, site.orgId]);
  const enter = async () => {
    if (pending.current) return;
    pending.current = true;
    setBusy(true);
    const request = ++sequence.current;
    try {
      const latest = latestHistory(await api.get<AssessmentHistoryRow[]>(`/sites/${site.id}/assessments`));
      if (request !== sequence.current) return;
      if (latest) ui.openModal(<DiagnosisChoiceModal site={site} latest={latest} originKey={loc.key} canStart={me?.role === 'CORP'} />);
      else nav(journeyUrl('/diagnosis', { siteId: site.id, orgId: site.orgId }), {
        state: me?.role === 'CORP' ? { diagnosisEntry: { siteId: site.id, mode: 'new' } satisfies DiagnosisEntryIntent } : undefined,
      });
    } catch (e) {
      if (request === sequence.current) ui.fail(e);
    } finally {
      if (request === sequence.current) { pending.current = false; setBusy(false); }
    }
  };
  return <button type="button" className={className} style={style} disabled={busy} aria-busy={busy} onClick={enter}>
    {children ?? <>진단하기 <span aria-hidden="true">→</span></>}
  </button>;
}

export function DiagnosisChoiceModal({ site, latest, originKey, canStart }: {
  site: Site; latest: AssessmentHistoryRow; originKey: string; canStart: boolean;
}) {
  const ui = useUI();
  const nav = useNavigate();
  const loc = useLocation();
  // 창을 연 뒤 다른 화면·고객사로 이동했으면 이전 사업장의 선택 창을 남기지 않는다.
  useEffect(() => { if (loc.key !== originKey) ui.closeModal(); }, [loc.key, originKey, ui]);
  const enter = (mode: 'past' | 'new') => {
    if (loc.key !== originKey || (mode === 'new' && !canStart)) return;
    ui.closeModal();
    nav(journeyUrl('/diagnosis', { siteId: site.id, orgId: site.orgId }), {
      state: { diagnosisEntry: { siteId: site.id, mode, ...(mode === 'past' ? { assessmentId: latest.id } : {}) } satisfies DiagnosisEntryIntent },
    });
  };
  return <>
    <h3>최근에 진단한 이력이 있습니다. 해당 결과를 보여드릴까요?</h3>
    <p className="s">{site.name} · {displayDateTime(latest.createdAt)}</p>
    {!canStart && <p className="note">새 진단은 기업 담당자가 진행할 수 있습니다.</p>}
    <div className="btns">
      <button type="button" className="ghost" onClick={() => enter('past')}>지난 분석 보기</button>
      <button type="button" className="primary" disabled={!canStart} onClick={() => enter('new')}>새로 분석하기</button>
    </div>
  </>;
}
