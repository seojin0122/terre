// PDF 근거 후보 분석 화면(#158). 보고서 근거 입력 창 · 컨설턴트 검토 창 · 관리자 업로드 화면이 같이 쓴다.
// - 분석은 사용자가 지표를 골라 버튼을 눌렀을 때만 요청한다(파일 첨부만으로 실행하지 않는다).
// - 최초 POST 는 최대 900초 걸리는 동기 요청이다. 진행률 · 완료 시간을 만들지 않고, 응답이 끊기면 이력으로 복구한다.
// - 실행 · 파일이 바뀌면 늦게 온 응답 · 폴링이 새 화면을 덮지 않는다(createGate · 함수형 갱신).
// - 후보는 모두 AI 예측이다. 근거 입력에 쓰기는 기존 수동 폼에 초안만 넣고, 범위 등록은 원문을 본 뒤 순번만 보낸다.
// - 원문 · 측정값은 화면 상태에만 둔다(주소 · 콘솔 · 브라우저 저장소에 남기지 않는다).

import { useEffect, useRef, useState, type ReactNode } from 'react';
import {
  ApiError,
  PDF_ANALYSIS_LIMITS,
  screeningApi,
  type PdfAnalysis,
  type PdfAnalysisDefinition,
  type PdfCandidate,
  type RangeEvidence,
  type Role,
} from '../lib/api';
import {
  ANALYSIS_STATUS,
  EVIDENCE_TYPE,
  MEASUREMENT_KIND,
  PREDICTED_NOTE,
  RANGE_STATUS,
  STATEMENT_KIND,
  UNIT_STATUS,
  analysisErrorMessage,
  analysisPermissions,
  canRegisterIn,
  canRetry,
  createGate,
  evidenceDraft,
  findRun,
  groupCandidates,
  indicatorSelectionProblem,
  isNotRegistered,
  mayStillRun,
  measurementValue,
  mergeChoices,
  rangeSelectionProblem,
  rangeSite,
  rangeText,
  regionStyle,
  selectableRanges,
  type AnalysisIndicator,
  type EvidenceDraft,
  type Tone,
} from '../lib/pdfAnalysis';
import { Modal } from '../components/Modal';
import '../styles/pdf-analysis.css';

/** PROCESSING 실행을 다시 확인하는 간격(ms). 진행률을 만들지 않고 서버 상태만 다시 읽는다 */
const POLL_MS = 10_000;

const dateTime = (iso: string | null | undefined) => {
  if (!iso) return '';
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('ko-KR', { dateStyle: 'short', timeStyle: 'short' });
};

function Badge({ tone, children }: { tone: Tone; children: ReactNode }) {
  return <span className={`pa-badge ${tone}`}>{children}</span>;
}

export interface PdfAnalysisPanelProps {
  uploadId: number;
  fileName?: string | null;
  role: Role | undefined;
  /** 첨부·문서 안에서 기존 이력만 확인한다. 새 분석·범위 등록·근거 입력은 제공하지 않는다 */
  historyOnly?: boolean;
  /** 고를 수 있는 활성 지표. 비면 이력에 있던 분석 당시 지표만 고른다 */
  indicators?: AnalysisIndicator[];
  /** 처음 골라 둘 지표 */
  defaultIndicatorIds?: number[];
  /** 기업 · 사업장 맥락(보이기 · 사업장별 범위 등록에 쓴다) */
  orgName?: string | null;
  siteId?: number | null;
  siteName?: string | null;
  /** 근거 입력 폼에서 열었을 때: 이 지표의 후보만 '근거 입력에 사용' 할 수 있다 */
  useFor?: { indicatorId: number; inputType: string | null };
  onUse?: (draft: EvidenceDraft, candidate: PdfCandidate) => void;
}

/** 파일 하나의 분석 요청 · 이력 · 결과. 파일이 바뀌면 부모가 key 로 새로 그린다 */
export function PdfAnalysisPanel(props: PdfAnalysisPanelProps) {
  const { uploadId, fileName, role, historyOnly = false, indicators = [], defaultIndicatorIds = [], orgName, siteId = null, siteName, useFor, onUse } = props;
  const perms = analysisPermissions(role);
  const [gate] = useState(createGate);
  const [history, setHistory] = useState<{ rows?: PdfAnalysis[]; error?: string } | null>(null);
  const [historyRev, setHistoryRev] = useState(0);
  const [current, setCurrent] = useState<PdfAnalysis | null>(null);
  const [picked, setPicked] = useState<number[]>(() => [...new Set(defaultIndicatorIds)]);
  const [requesting, setRequesting] = useState<'new' | 'retry' | null>(null);
  const busyRef = useRef(false);
  const [message, setMessage] = useState<{ tone: Tone; text: string } | null>(null);
  const [mismatch, setMismatch] = useState<Set<number>>(() => new Set());
  const [active, setActive] = useState<number | null>(null);

  // 화면을 떠나면 진행 중인 요청의 응답을 버린다(서버 분석을 취소하지는 않는다)
  useEffect(() => () => { gate.next(); }, [gate]);

  // 파일별 실행 이력. 처음에는 같은 지표 묶음의 최근 실행(없으면 가장 최근 실행)을 보여 준다
  useEffect(() => {
    let live = true;
    screeningApi.history(uploadId)
      .then(rows => {
        if (!live) return;
        const list = Array.isArray(rows) ? rows : [];
        setHistory({ rows: list });
        setCurrent(prev => {
          if (!prev) return findRun(list, defaultIndicatorIds) ?? list[0] ?? null;
          const fresh = list.find(r => r.id === prev.id);
          return fresh && fresh.updatedAt >= prev.updatedAt ? fresh : prev;
        });
      })
      .catch(e => live && setHistory({ error: analysisErrorMessage(e) }));
    return () => { live = false; };
    // 처음 골라 둘 지표는 처음 한 번만 쓴다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [uploadId, historyRev]);

  // 처리 중인 실행은 서버 상태만 다시 읽는다. 다른 실행을 고르면 이 확인은 버린다
  const currentId = current?.id;
  const processing = current?.status === 'PROCESSING';
  const [pollRev, setPollRev] = useState(0);
  useEffect(() => {
    if (currentId == null || !processing) return;
    let live = true;
    const timer = setTimeout(() => {
      screeningApi.read(currentId)
        .then(res => {
          if (!live) return;
          setCurrent(prev => (prev?.id === res.id ? res : prev));
          if (res.status !== 'PROCESSING') setHistoryRev(v => v + 1);
          else setPollRev(v => v + 1);
        })
        .catch(e => {
          if (!live) return;
          setMessage({ tone: 'warn', text: `${analysisErrorMessage(e)} 잠시 뒤 '상태 다시 확인' 을 눌러 주세요.` });
        });
    }, POLL_MS);
    return () => { live = false; clearTimeout(timer); };
  }, [currentId, processing, pollRev]);

  const choices = mergeChoices(indicators, history?.rows ?? []);
  const toggle = (id: number) => setPicked(list => (list.includes(id) ? list.filter(x => x !== id) : [...list, id]));

  const select = (run: PdfAnalysis) => {
    gate.next();
    setCurrent(run);
    setActive(null);
    setMessage(null);
  };

  const recover = async (ids: number[], token: number) => {
    try {
      const rows = await screeningApi.history(uploadId);
      if (!gate.isCurrent(token)) return;
      setHistory({ rows });
      const run = findRun(rows, ids);
      if (run) {
        setCurrent(run);
        setMessage({ tone: 'warn', text: '응답은 끊겼지만 같은 지표의 실행을 이력에서 찾았습니다. 아래 상태를 확인해 주세요.' });
      }
    } catch {
      /* 이력도 못 받으면 위 오류 문구를 그대로 둔다 */
    }
  };

  const request = async (retry: boolean) => {
    if (historyOnly || busyRef.current) return;
    const ids = retry && current ? current.indicators.map(d => d.id) : picked;
    const problem = indicatorSelectionProblem(ids);
    if (problem) { setMessage({ tone: 'bad', text: problem }); return; }
    busyRef.current = true;
    setRequesting(retry ? 'retry' : 'new');
    setMessage(null);
    const token = gate.next();
    try {
      const res = await screeningApi.analyze(uploadId, ids, retry);
      if (!gate.isCurrent(token)) return;
      setCurrent(res);
      setActive(null);
      if (res.status === 'PROCESSING') setMessage({ tone: 'busy', text: '같은 지표로 이미 처리 중인 실행이 있습니다. 끝나면 결과를 보여 드립니다.' });
    } catch (e) {
      if (!gate.isCurrent(token)) return;
      setMessage({ tone: 'bad', text: analysisErrorMessage(e, 'analyze') });
      if (mayStillRun(e)) await recover(ids, token);
    } finally {
      busyRef.current = false;
      setRequesting(null);
      setHistoryRev(v => v + 1);
    }
  };

  const recheck = async () => {
    if (!current) return;
    const id = current.id;
    try {
      const res = await screeningApi.read(id);
      setCurrent(prev => (prev?.id === res.id ? res : prev));
      setMessage(null);
    } catch (e) {
      setMessage({ tone: 'bad', text: analysisErrorMessage(e) });
    }
  };

  const selectionProblem = indicatorSelectionProblem(picked);
  return (
    <div className="pa">
      <div className="pa-context">
        <span>파일: <b>{fileName ?? `업로드 #${uploadId}`}</b></span>
        {orgName && <span>기업: <b>{orgName}</b></span>}
        <span>범위: <b>{siteId != null ? siteName ?? `사업장 #${siteId}` : '기업 전체'}</b></span>
      </div>

      {!historyOnly && perms.analyze && <section className="pa-request" aria-label="분석 요청">
        <h3>분석할 지표 고르기</h3>
        <p className="pa-hint">
          PDF는 500 MiB · {PDF_ANALYSIS_LIMITS.maxPages}쪽까지 분석합니다. 지표는 1~{PDF_ANALYSIS_LIMITS.maxIndicators}개를 고릅니다.
          분석은 최대 {PDF_ANALYSIS_LIMITS.requestSeconds / 60}분 걸릴 수 있고, 창을 닫거나 연결이 끊겨도 서버 분석은 취소되지 않습니다.
          IBAT · WWF BRF 같은 열람용 자료는 분석할 수 없습니다.
        </p>
        {choices.length === 0 ? <p className="muted">고를 수 있는 지표가 없습니다. 보고서 화면에서 근거항목을 열어 분석해 주세요.</p> : (
          <fieldset className="pa-indicators" disabled={requesting !== null}>
            <legend>지표 {picked.length}개 선택</legend>
            {choices.map(d => (
              <label key={d.id}>
                <input type="checkbox" checked={picked.includes(d.id)} onChange={() => toggle(d.id)} />
                <small>{d.code}</small> {d.name}{d.siteScoped && <small className="muted"> · 사업장별</small>}
              </label>
            ))}
          </fieldset>
        )}
        <div className="btns left">
          <button type="button" className="btn primary" disabled={requesting !== null || !!selectionProblem} onClick={() => request(false)}>
            {requesting === 'new' ? '분석 중…' : '분석 요청'}
          </button>
        </div>
        {requesting && <p className="pa-wait" role="status">
          서버가 분석하고 있습니다. 최대 {PDF_ANALYSIS_LIMITS.requestSeconds / 60}분 걸릴 수 있습니다. 진행률은 서버가 알려 주지 않아 표시하지 않습니다.
        </p>}
      </section>}

      {message && <p className={`pa-msg ${message.tone}`} role={message.tone === 'bad' ? 'alert' : 'status'}>{message.text}</p>}

      <RunHistory history={history} currentId={current?.id ?? null} onSelect={select} onRetry={() => setHistoryRev(v => v + 1)} />

      {current && <>
        <AnalysisSummary analysis={current} retrying={requesting === 'retry'} disabled={requesting !== null}
          onRetry={historyOnly ? undefined : () => request(true)} onRecheck={recheck} />
        {mismatch.has(current.id) && <p className="pa-msg bad" role="alert">
          분석 당시 원본이 바뀌었거나 삭제되었습니다. 이 결과로는 새 범위 등록을 진행하지 않습니다. 기존 등록은 볼 수 있습니다.
        </p>}
        <CandidateList analysis={current} active={active} onActivate={setActive}
          useFor={!historyOnly && perms.useForInput ? useFor : undefined} onUse={!historyOnly && perms.useForInput ? onUse : undefined}
          renderReview={c => (
            <CandidateReview key={`${current.id}:${c.ordinal}:${siteId ?? 'org'}`} analysis={current} candidate={c}
              canRegister={!historyOnly && perms.registerRange} siteId={siteId} mismatch={mismatch.has(current.id)}
              onMismatch={() => setMismatch(set => new Set(set).add(current.id))} />
          )} />
      </>}
    </div>
  );
}

function RunHistory({ history, currentId, onSelect, onRetry }: {
  history: { rows?: PdfAnalysis[]; error?: string } | null;
  currentId: number | null;
  onSelect: (run: PdfAnalysis) => void;
  onRetry: () => void;
}) {
  if (!history) return <p className="muted" role="status">이 파일의 분석 이력을 확인하고 있습니다…</p>;
  if (history.error) return <p className="pa-msg bad" role="alert">{history.error} <button type="button" className="text-btn" onClick={onRetry}>다시 불러오기</button></p>;
  if (!history.rows?.length) return <p className="muted">이 파일의 분석 이력이 없습니다.</p>;
  return (
    <section className="pa-history" aria-label="분석 이력">
      <h3>분석 이력 <small className="muted">(최신순)</small></h3>
      <ul>
        {history.rows.map(run => {
          const st = ANALYSIS_STATUS[run.status] ?? { label: run.status, tone: 'muted' as Tone };
          return (
            <li key={run.id} className={run.id === currentId ? 'on' : undefined}>
              <button type="button" className="text-btn" aria-pressed={run.id === currentId} onClick={() => onSelect(run)}>
                <Badge tone={st.tone}>{st.label}</Badge> 실행 #{run.id} · {run.indicators.map(d => d.code).join(', ')} · {dateTime(run.updatedAt)} · 시도 {run.attempts}회
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/** 실행 상태 · 경고 · 처리 단위. 서버가 준 단위만 보이고 진행률을 만들지 않는다 */
export function AnalysisSummary({ analysis, retrying = false, disabled = false, onRetry, onRecheck }: {
  analysis: PdfAnalysis;
  retrying?: boolean;
  disabled?: boolean;
  onRetry?: () => void;
  onRecheck?: () => void;
}) {
  const st = ANALYSIS_STATUS[analysis.status] ?? { label: analysis.status, desc: '', tone: 'muted' as Tone };
  const codes = new Map(analysis.indicators.map(d => [d.id, d.code]));
  const failed = analysis.units.filter(u => u.status === 'FAILED').length;
  return (
    <section className="pa-summary" aria-label="분석 결과 상태">
      <h3><Badge tone={st.tone}>{st.label}</Badge> 실행 #{analysis.id}</h3>
      <p>{st.desc}</p>
      <p className="pa-meta">
        원본 {analysis.pageCount}쪽 · 후보 {analysis.candidates.length}개 · 시도 {analysis.attempts}회 · 분석기 {analysis.extractor}
        {analysis.errorCode && <> · 오류 코드 <code>{analysis.errorCode}</code></>}
      </p>
      {analysis.warnings.length > 0 && <ul className="pa-warnings" aria-label="경고">
        {analysis.warnings.map((w, i) => <li key={i}>{w}</li>)}
      </ul>}
      {analysis.units.length > 0 && <table className="pa-units">
        <caption>처리 단위 {analysis.units.length}개{failed ? ` · 실패 ${failed}개` : ''}</caption>
        <thead><tr><th>쪽</th><th>지표</th><th>상태</th><th>오류</th><th>시도</th></tr></thead>
        <tbody>
          {analysis.units.map((u, i) => {
            const us = UNIT_STATUS[u.status] ?? { label: u.status, tone: 'muted' as Tone };
            return (
              <tr key={i}>
                <td data-label="쪽">{u.firstPage === u.lastPage ? `${u.firstPage}쪽` : `${u.firstPage}~${u.lastPage}쪽`}</td>
                <td data-label="지표">{u.indicatorIds.map(id => codes.get(id) ?? `#${id}`).join(', ')}</td>
                <td data-label="상태"><Badge tone={us.tone}>{us.label}</Badge></td>
                <td data-label="오류">{u.errorCode ? <code>{u.errorCode}</code> : '-'}</td>
                <td data-label="시도">{u.attempts}회</td>
              </tr>
            );
          })}
        </tbody>
      </table>}
      <div className="btns left">
        {canRetry(analysis.status) && onRetry && <button type="button" className="btn" disabled={disabled} onClick={onRetry}>
          {retrying ? '다시 분석하는 중…' : '실패 · 미처리 단위만 다시 분석'}
        </button>}
        {analysis.status === 'PROCESSING' && onRecheck && <button type="button" className="btn" onClick={onRecheck}>상태 다시 확인</button>}
      </div>
    </section>
  );
}

function CandidateList({ analysis, active, onActivate, useFor, onUse, renderReview }: {
  analysis: PdfAnalysis;
  active: number | null;
  onActivate: (ordinal: number | null) => void;
  useFor?: PdfAnalysisPanelProps['useFor'];
  onUse?: PdfAnalysisPanelProps['onUse'];
  renderReview: (c: PdfCandidate) => ReactNode;
}) {
  if (analysis.candidates.length === 0) return null;
  return (
    <section className="pa-candidates" aria-label="근거 후보">
      <p className="pa-msg warn">{PREDICTED_NOTE}</p>
      {groupCandidates(analysis).map(({ def, pages, count }) => (
        <div key={def.id} className="pa-indicator">
          <h3><small>{def.code}</small> {def.name} <small className="muted">· 후보 {count}개</small></h3>
          {count === 0 ? <p className="muted">이 지표의 후보가 없습니다.</p> : pages.map(({ page, candidates }) => (
            <div key={page} className="pa-page">
              <h4>{page}쪽</h4>
              {candidates.map(c => (
                <CandidateCard key={c.ordinal} candidate={c} def={def} active={active === c.ordinal}
                  onToggle={() => onActivate(active === c.ordinal ? null : c.ordinal)}
                  draftFor={useFor && onUse && c.indicatorId === useFor.indicatorId ? useFor.inputType : undefined}
                  onUse={onUse}>
                  {active === c.ordinal && renderReview(c)}
                </CandidateCard>
              ))}
            </div>
          ))}
        </div>
      ))}
    </section>
  );
}

/** 후보 하나. 응답 값을 그대로 보이고 계획 · 미측정 · 이미지 관찰을 실적처럼 꾸미지 않는다 */
export function CandidateCard({ candidate: c, def, active = false, onToggle, draftFor, onUse, children }: {
  candidate: PdfCandidate;
  def: PdfAnalysisDefinition;
  active?: boolean;
  onToggle?: () => void;
  /** 근거 입력에 쓸 수 있으면 그 근거항목의 입력 방식(undefined 면 버튼 없음) */
  draftFor?: string | null;
  onUse?: PdfAnalysisPanelProps['onUse'];
  children?: ReactNode;
}) {
  const draft = draftFor !== undefined ? evidenceDraft(c, draftFor) : null;
  return (
    <article className={`pa-card${active ? ' on' : ''}`} aria-label={`후보 ${c.ordinal + 1}`}>
      <div className="pa-card-h">
        <Badge tone="muted">{EVIDENCE_TYPE[c.evidenceType] ?? c.evidenceType}</Badge>
        <Badge tone={c.statementKind === 'DOCUMENTED' ? 'done' : 'warn'}>{STATEMENT_KIND[c.statementKind] ?? c.statementKind}</Badge>
        <Badge tone="muted">AI 예측 · 검토 필요</Badge>
        <small className="muted">후보 #{c.ordinal}</small>
      </div>
      {c.quote ? <blockquote className="pa-quote">{c.quote}</blockquote> : <p className="muted">원문 인용 없음(이미지 관찰 후보)</p>}
      <dl className="pa-kv">
        {c.valueText != null && <><dt>값</dt><dd>{c.valueText}</dd></>}
        <dt>기간</dt><dd>{c.period ?? '원문에서 확인 안 됨'}</dd>
        <dt>대상</dt><dd>{c.scope ?? '원문에서 확인 안 됨'}</dd>
      </dl>
      {c.measurements.length > 0 && <table className="pa-measure">
        <caption>측정값 {c.measurements.length}개(원문 문자열 그대로)</caption>
        <thead><tr><th>항목</th><th>값</th><th>성격</th><th>기간</th><th>대상</th><th>집계</th></tr></thead>
        <tbody>
          {c.measurements.map((m, i) => (
            <tr key={i}>
              <td data-label="항목">{m.metric ?? '-'}</td>
              <td data-label="값">{measurementValue(m)}</td>
              <td data-label="성격">{MEASUREMENT_KIND[m.kind] ?? m.kind}</td>
              <td data-label="기간">{m.period ?? '-'}</td>
              <td data-label="대상">{m.scope ?? '-'}</td>
              <td data-label="집계">{m.aggregation ?? '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>}
      {c.visualEvidence.length > 0 && <ul className="pa-visual" aria-label="이미지 관찰">
        {c.visualEvidence.map((v, i) => (
          <li key={i}><Badge tone="warn">이미지 관찰 · 미검증</Badge> {v.page}쪽 · {v.observation ?? '관찰 없음'}
            {v.transcribedText && <> · 판독: “{v.transcribedText}”</>}</li>
        ))}
      </ul>}
      {c.visualRanges.length > 0 && <ul className="pa-ranges" aria-label="범위값">
        {c.visualRanges.map((r, i) => (
          <li key={i}>
            <Badge tone={r.status === 'OCR_MATCHED' ? 'done' : 'warn'}>{RANGE_STATUS[r.status] ?? r.status}</Badge>{' '}
            {r.metric ?? '항목 없음'} {rangeText(r)} · {r.period ?? '기간 확인 안 됨'} · {r.page}쪽
          </li>
        ))}
      </ul>}
      <div className="btns left">
        {onToggle && <button type="button" className="mini" aria-expanded={active} onClick={onToggle}>{active ? '원문 대조 닫기' : '원문 대조'}</button>}
        {draftFor !== undefined && onUse && (draft
          ? <button type="button" className="mini primary" onClick={() => onUse(draft, c)}>근거 입력에 사용</button>
          : <small className="muted">그대로 넣을 수 있는 단일 값이 아닙니다. 원문을 보고 직접 입력해 주세요.</small>)}
      </div>
      {def.siteScoped && <small className="muted">사업장별 지표입니다.</small>}
      {children}
    </article>
  );
}

/** 원문 쪽 그림 · OCR 위치 · 범위 등록. 원문을 연 뒤에만 새 등록을 보낸다 */
export function CandidateReview({ analysis, candidate: c, canRegister, siteId, mismatch, onMismatch }: {
  analysis: PdfAnalysis;
  candidate: PdfCandidate;
  canRegister: boolean;
  siteId: number | null;
  mismatch: boolean;
  onMismatch: () => void;
}) {
  const def = analysis.indicators.find(d => d.id === c.indicatorId);
  const pages = [...new Set([c.page, ...c.visualEvidence.map(v => v.page), ...c.visualRanges.map(r => r.page)])]
    .filter(p => p >= 1 && p <= Math.min(analysis.pageCount || PDF_ANALYSIS_LIMITS.maxPages, PDF_ANALYSIS_LIMITS.maxPages))
    .sort((a, b) => a - b);
  const [page, setPage] = useState(pages[0] ?? c.page);
  const [seen, setSeen] = useState<Set<number>>(() => new Set());
  const selectable = selectableRanges(c);
  const [picked, setPicked] = useState<number[]>([]);
  const site = rangeSite(!!def?.siteScoped, siteId);
  const siteForRead = 'siteId' in site ? site.siteId : null;
  const hasRanges = c.visualRanges.length > 0;
  const [registered, setRegistered] = useState<{ data?: RangeEvidence; none?: boolean; error?: string } | null>(null);
  const [rev, setRev] = useState(0);
  /** 등록 조회 순번. 등록 POST 가 성공하면 그보다 먼저 보낸 조회 응답은 버린다(늦은 404 가 등록 표시를 덮지 않게) */
  const [readGate] = useState(createGate);
  const [busy, setBusy] = useState(false);
  const busyRef = useRef(false);
  const [error, setError] = useState<string | null>(null);

  // 이미 등록한 범위 근거(재분석 · 처리 중에도 조회한다)
  useEffect(() => {
    if (!hasRanges || !('siteId' in site)) return;
    let live = true;
    const token = readGate.next();
    const current = () => live && readGate.isCurrent(token);
    screeningApi.rangeEvidence(analysis.id, c.ordinal, siteForRead)
      .then(data => current() && setRegistered({ data }))
      .catch(e => current() && setRegistered(isNotRegistered(e) ? { none: true } : { error: analysisErrorMessage(e, 'rangeRead') }));
    return () => { live = false; };
    // site 객체는 매번 새로 만들어지므로 사업장 번호로만 다시 받는다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [analysis.id, c.ordinal, siteForRead, hasRanges, rev]);

  const checkedSource = seen.has(c.page) || c.visualRanges.some(r => seen.has(r.page));
  const blocked = !canRegisterIn(analysis.status)
    ? analysis.status === 'PROCESSING' ? '재분석이 처리 중이라 새 등록을 할 수 없습니다. 기존 등록은 볼 수 있습니다.' : '이 실행 상태에서는 범위를 등록할 수 없습니다.'
    : mismatch ? '분석 당시 원본과 달라 새 등록을 진행하지 않습니다.'
    : 'problem' in site ? site.problem
    : !checkedSource ? '원문 쪽을 먼저 열어 대조한 뒤 등록할 수 있습니다.'
    : null;

  const register = async () => {
    if (!canRegister || busyRef.current || blocked || !('siteId' in site)) return;
    const problem = rangeSelectionProblem(c, picked);
    if (problem) { setError(problem); return; }
    busyRef.current = true;
    setBusy(true);
    setError(null);
    try {
      const data = await screeningApi.registerRanges(analysis.id, c.ordinal, [...picked].sort((a, b) => a - b), site.siteId);
      readGate.next();
      setRegistered({ data });
    } catch (e) {
      setError(analysisErrorMessage(e, 'range'));
      if (e instanceof ApiError && e.code === 'PDF_RANGE_ALREADY_REGISTERED') setRev(v => v + 1);
      if (e instanceof ApiError && e.code === 'UPLOAD_PAGE_NOT_FOUND') onMismatch();
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  };

  const regions = [
    ...(page === c.page ? c.ocrRegions.map(region => ({ region, kind: 'ocr' as const })) : []),
    ...c.visualRanges.flatMap((r, i) => (r.page === page && r.region ? [{ region: r.region, kind: picked.includes(i) ? 'picked' as const : 'range' as const }] : [])),
  ];
  return (
    <div className="pa-review">
      {pages.length > 1 && <div className="pa-pages" role="group" aria-label="원문 쪽">
        {pages.map(p => <button key={p} type="button" className={`mini${p === page ? ' primary' : ''}`} aria-pressed={p === page} onClick={() => setPage(p)}>{p}쪽</button>)}
      </div>}
      <PagePreview key={`${analysis.id}:${page}`} analysisId={analysis.id} page={page} regions={regions}
        onLoaded={() => setSeen(s => new Set(s).add(page))} onMismatch={onMismatch} />

      {hasRanges && <div className="pa-register">
        <h4>범위 검토 · 등록</h4>
        <p className="pa-hint">OCR 위치가 대조된 범위만 등록할 수 있습니다. 등록은 수치를 다시 보내지 않고 고른 범위의 순번만 보냅니다.
          등록해도 대표 수동값 · 공시 충족 · 진단 · 과거 보고서는 바뀌지 않습니다.</p>
        {registered === null && 'siteId' in site ? <p className="muted" role="status">등록 내용을 확인하고 있습니다…</p>
          : registered?.error ? <p className="pa-msg bad" role="alert">{registered.error}</p>
          : registered?.data ? <RegisteredRange evidence={registered.data} />
          : null}
        {canRegister && !registered?.data && <>
          <fieldset className="pa-range-pick" disabled={busy}>
            <legend>등록할 범위({picked.length}개)</legend>
            {c.visualRanges.map((r, i) => (
              <label key={i} className={selectable.includes(i) ? undefined : 'muted'}>
                <input type="checkbox" disabled={!selectable.includes(i)} checked={picked.includes(i)}
                  onChange={() => setPicked(list => (list.includes(i) ? list.filter(x => x !== i) : [...list, i]))} />
                {r.metric ?? '항목 없음'} {rangeText(r)} · {r.period ?? '기간 확인 안 됨'} · {r.page}쪽 · {RANGE_STATUS[r.status] ?? r.status}
              </label>
            ))}
          </fieldset>
          {blocked && <p className="muted">{blocked}</p>}
          {error && <p className="pa-msg bad" role="alert">{error}</p>}
          <button type="button" className="btn primary" disabled={busy || !!blocked || picked.length === 0} onClick={register}>
            {busy ? '등록 중…' : '원문 확인 후 범위 등록'}
          </button>
        </>}
      </div>}
    </div>
  );
}

function RegisteredRange({ evidence }: { evidence: RangeEvidence }) {
  const d = evidence.details;
  return (
    <div className="pa-registered" role="status">
      <div><Badge tone="done">범위 검토 · 등록됨</Badge> {dateTime(evidence.reviewedAt)}
        {d && <> · 원문 성격: {STATEMENT_KIND[d.statementKind] ?? d.statementKind}</>}</div>
      {d && <>
        <ul>{d.ranges.map((r, i) => <li key={i}>{r.metric ?? '항목 없음'} {rangeText(r)} · {r.period ?? '기간 확인 안 됨'} · {r.page}쪽</li>)}</ul>
      </>}
      <small className="muted">대표 수동값과 따로 보관되며 공시 충족 · 검증 상태를 바꾸지 않습니다.</small>
    </div>
  );
}

/** 분석 당시 파일과 대조한 쪽 그림. 다른 쪽 · 실행으로 바뀌면 이전 그림 주소를 정리한다 */
function PagePreview({ analysisId, page, regions, onLoaded, onMismatch }: {
  analysisId: number;
  page: number;
  regions: { region: number[]; kind: 'ocr' | 'range' | 'picked' }[];
  onLoaded: () => void;
  onMismatch: () => void;
}) {
  const [state, setState] = useState<{ url?: string; error?: string } | null>(null);
  useEffect(() => {
    let live = true;
    let url: string | null = null;
    screeningApi.page(analysisId, page)
      .then(blob => {
        if (!live) return;
        url = URL.createObjectURL(blob);
        setState({ url });
        onLoaded();
      })
      .catch(e => {
        if (!live) return;
        setState({ error: analysisErrorMessage(e, 'page') });
        if (e instanceof ApiError && e.code === 'UPLOAD_PAGE_NOT_FOUND') onMismatch();
      });
    return () => {
      live = false;
      if (url) URL.revokeObjectURL(url);
    };
    // 부모의 알림 함수는 매번 새로 만들어진다. 실행 · 쪽이 바뀔 때만 다시 받는다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [analysisId, page]);
  if (!state) return <p className="muted" role="status">{page}쪽 원문을 불러오고 있습니다…</p>;
  if (state.error) return <p className="pa-msg bad" role="alert">{state.error}</p>;
  return (
    <figure className="pa-preview">
      <div className="pa-preview-img">
        <img src={state.url} alt={`분석 당시 원문 ${page}쪽`} />
        {regions.map((r, i) => {
          const style = regionStyle(r.region);
          return style ? <span key={i} className={`pa-region ${r.kind}`} style={style} aria-hidden="true" /> : null;
        })}
      </div>
      <figcaption>분석 당시 원문 {page}쪽 · 파란 테두리: OCR 위치 · 초록 테두리: 범위 위치(고르면 진하게)</figcaption>
    </figure>
  );
}

/** 대화상자로 연 분석 화면(컨설턴트의 보고서 검토). 기업 담당자는 근거 입력 창 안에서 연다 */
export function PdfAnalysisModal({ title = 'PDF 분석 검토', onClose, ...panel }: PdfAnalysisPanelProps & { title?: string; onClose: () => void }) {
  return (
    <Modal title={title} className="wide pa-modal" onClose={onClose}>
      <PdfAnalysisPanel key={panel.uploadId} {...panel} />
      <div className="form-btns"><button type="button" className="btn" onClick={onClose}>닫기</button></div>
    </Modal>
  );
}
