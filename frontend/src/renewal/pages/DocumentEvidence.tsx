// 문서 근거 검토(보고서 안의 한 화면): PDF 에서 찾은 공시 근거 후보를 원문과 대조해 승인한다.
// 컨설턴트의 종 후보 검토(pages/Review.tsx)와 다른 일이다. 여기서는 기업 문서의 내용을 공시 항목의 근거로 등록한다.
// AI 제안만으로 충족이 되지 않는다. 사용자가 원문을 확인하고 저장한 내용만 근거가 되고, 승인으로 검증 상태가 올라가지 않는다.

import { useEffect, useMemo, useRef, useState } from 'react';
import { api, ApiError, type IndicatorRow } from '../lib/api';
import { documentAnalysisClient, documentAnalysisMode, type AnalysisCandidate, type AnalysisIndicator, type DocumentAnalysis, type DocumentAnalysisClient, type VisualRange } from '../lib/documentAnalysis';
import {
  actualMeasurements, approvalBlock, byIndicator, canRetry, draftFrom, errorText, indicatorsToAnalyze, isFinished, MEASUREMENT_TEXT, mergeDocuments, mergeRun, nextAnalysis, numericValue, pickRun,
  RANGE_TEXT, forgetDocument, readDocuments, readExcluded, rememberDocument, runLabel, runOfDocument, STATE_TEXT, STATEMENT_TEXT, STATUS_TEXT, UNIT_TEXT, unitSummary, verificationNote, warningText, writeExcluded,
  type ApprovalDraft, type CandidateState, type KnownDocument, type NextAnalysis,
} from '../lib/documentReview';
import { validEvidenceNumber } from '../lib/evidenceInput';
import { fwShort } from '../lib/format';
import { useUI } from '../lib/ui';
import { ExplainModal } from '../components/Modals';
import { Empty, Spinner } from '../components/Common';

/** 이 서버의 첨부 한도(UploadRules). 팀 서버는 PDF 500MiB 를 받는다 */
const MAX_PDF_BYTES = 30 * 1024 * 1024;
const POLL_MS = 2500;

interface Props {
  framework: string; frameworkName: string; rows: IndicatorRow[]; fulfilled: number; total: number;
  sites: { id: number; name: string }[]; scopeSiteId: number | null; orgId: number | null; corp: boolean;
  scopeKey: string; onSaved: () => void; onOpenItem: (indicatorId: number) => void;
}

const definitionOf = (r: IndicatorRow, framework: string): AnalysisIndicator => ({ id: r.indicatorId, framework, code: r.code, name: r.name, requirements: r.guide, inputType: r.inputType, siteScoped: r.siteScoped });
const failText = (e: unknown) => (e instanceof ApiError ? e.message : '요청을 처리하지 못했습니다. 잠시 후 다시 시도하세요.');

export function DocumentEvidence(props: Props) {
  const { framework, rows, scopeKey, onSaved } = props;
  const ui = useUI();
  const [client, setClient] = useState<DocumentAnalysisClient | null>(null);
  const [known, setKnown] = useState<KnownDocument[]>(() => readDocuments(scopeKey));
  const [docId, setDocId] = useState<number | null>(null);
  // 이 문서의 분석 실행(최신순)과 사용자가 고른 실행. 고르지 않았으면 지금 공시 기준의 최신 실행을 보여 준다
  const [runs, setRuns] = useState<DocumentAnalysis[]>([]);
  const [runId, setRunId] = useState<number | null>(null);
  const [loading, setLoading] = useState(false);
  const [loadFailed, setLoadFailed] = useState(false);
  const [rejected, setRejected] = useState<string | null>(null);
  const [reloadTick, setReloadTick] = useState(0);
  // 문서를 바꾸면 늘어난다. 앞 문서에 보낸 요청의 늦은 응답과 실패를 버리는 데 쓴다
  const generation = useRef(0);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const fixture = documentAnalysisMode() === 'fixture';
  const [selection, setSelection] = useState({ client, docId, reloadTick, scopeKey });
  if (selection.client !== client || selection.docId !== docId || selection.reloadTick !== reloadTick || selection.scopeKey !== scopeKey) {
    setSelection({ client, docId, reloadTick, scopeKey });
    setRuns([]); setRunId(null); setRejected(null); setLoadFailed(false); setBusy(false);
    setProblem(null); setLoading(client != null && docId != null);
  }
  const [runFramework, setRunFramework] = useState(framework);
  if (runFramework !== framework) { setRunFramework(framework); setRunId(null); }

  useEffect(() => { void documentAnalysisClient().then(setClient); }, []);
  const documents = useMemo(() => mergeDocuments(known, rows.flatMap(r => r.evidence)), [known, rows]);
  const doc = documents.find(d => d.uploadId === docId) ?? null;

  // 문서를 고르면 저장된 분석을 찾는다
  useEffect(() => {
    generation.current += 1;
    if (!client || docId == null) return;
    let live = true;
    (async () => {
      const reason = (await client.rejectReason?.(docId)) ?? null;
      if (!live) return;
      if (reason) { setRejected(reason); return; }
      const list = await client.list(docId);
      if (live) setRuns(list.filter(run => run.uploadId === docId));
    })()
      .catch(e => {
        if (!live) return;
        if (e instanceof ApiError && e.status === 404) {
          // 파일이 없어졌다(시연 복원, 삭제). 브라우저 목록에서 빼고 선택을 푼다
          setKnown(forgetDocument(scopeKey, docId));
          setDocId(null);
          setProblem('이 파일을 찾을 수 없어 목록에서 뺐습니다. 다시 올려 주세요.');
          return;
        }
        setProblem(failText(e));
        setLoadFailed(true);
      })
      .finally(() => { if (live) setLoading(false); });
    return () => { live = false; };
  }, [client, docId, reloadTick, scopeKey]);

  const analysis = runOfDocument(runs.find(run => run.id === runId) ?? pickRun(runs, framework), docId);

  // 분석 중이면 끝날 때까지 상태를 다시 읽는다
  const processingId = analysis && !isFinished(analysis) ? analysis.id : null;
  useEffect(() => {
    if (!client || processingId == null) return;
    let live = true;
    let timer: ReturnType<typeof setTimeout>;
    const tick = () => {
      timer = setTimeout(() => {
        client.get(processingId).then(next => {
          if (!live) return;
          if (next.uploadId === docId) setRuns(prev => mergeRun(prev, next));
          if (!isFinished(next)) tick();
        })
          .catch(e => { if (live) { setProblem(failText(e)); tick(); } });
      }, POLL_MS);
    };
    tick();
    return () => { live = false; clearTimeout(timer); };
  }, [client, processingId, docId]);

  const upload = async (file: File | undefined) => {
    if (!file) return;
    if (!/\.pdf$/i.test(file.name)) return ui.toast('PDF 파일을 올려 주세요.');
    if (file.size > MAX_PDF_BYTES) return ui.toast('30MB 이하의 PDF를 올려 주세요.');
    setBusy(true); setProblem(null);
    try {
      const form = new FormData();
      form.append('file', file);
      const saved = await api.upload<{ id: number }>('/uploads', form);
      client?.forgetUpload?.(saved.id);
      setKnown(rememberDocument(scopeKey, { uploadId: saved.id, fileName: file.name }));
      setDocId(saved.id);
    } catch (e) { setProblem(failText(e)); } finally { setBusy(false); }
  };
  const uploadFixture = async () => {
    const { fixturePdf } = await import('../dev/documentFixture');
    await upload(await fixturePdf());
  };

  const targets = indicatorsToAnalyze(rows).map(r => definitionOf(r, framework));
  const next = nextAnalysis(analysis, targets, rows.map(r => definitionOf(r, framework)));
  const request = async (definitions: AnalysisIndicator[], retry: boolean) => {
    if (!client || docId == null || !definitions.length) return;
    const requested = docId;
    const asked = ++generation.current;
    setBusy(true); setProblem(null);
    try {
      const run = await client.analyze(requested, definitions.map(d => d.id), retry, definitions);
      if (asked !== generation.current) return; // 그사이 다른 문서를 골랐다
      if (run.uploadId !== requested) { setProblem('다른 문서의 분석 결과가 돌아와 표시하지 않았습니다. 다시 시도하세요.'); return; }
      if (!retry && runs.some(r => r.id === run.id)) ui.toast('같은 조건의 분석이 이미 있습니다.');
      setRuns(prev => mergeRun(prev, run));
      setRunId(run.id);
    } catch (e) {
      if (asked === generation.current) setProblem(failText(e));
    } finally {
      if (asked === generation.current) setBusy(false);
    }
  };

  return (
    <section className="card doc-review" aria-label="문서 근거 검토">
      <div className="card-h"><h2>문서 근거 검토</h2></div>
      <p className="note">PDF에서 찾은 후보를 원문과 대조해 공시 항목의 근거로 등록합니다. 승인하기 전에는 대응률에 반영되지 않습니다.</p>
      {fixture && <div className="notebox warn" role="note"><span><b>합성 자료로 보는 화면입니다.</b> 분석 서버를 연결하기 전이라 가상 문서의 결과를 보여 줍니다. 승인한 내용은 이 환경의 근거로 저장됩니다.</span></div>}

      <h3 className="doc-h">문서</h3>
      <div className="doc-pick">
        {fixture
          ? <button className="mini" disabled={busy} onClick={() => void uploadFixture()}>합성 문서 올리기</button>
          : <><label className="mini doc-upload"><input type="file" accept=".pdf,application/pdf" hidden disabled={busy} onChange={e => { void upload(e.target.files?.[0]); e.target.value = ''; }} />PDF 올리기</label>
            <small className="muted">30MB 이하</small></>}
      </div>
      {documents.length > 0
        ? <ul className="doc-list">{documents.map(d => (
          <li key={d.uploadId}><button className={d.uploadId === docId ? 'on' : ''} aria-pressed={d.uploadId === docId} onClick={() => setDocId(d.uploadId)}>{d.fileName}</button></li>))}</ul>
        : <p className="muted doc-empty">올린 문서가 없습니다.</p>}
      {problem && <p className="doc-problem" role="alert">{problem}</p>}

      {doc && <>
        <h3 className="doc-h">분석</h3>
        {loading ? <p className="muted"><Spinner /> 저장된 분석을 찾고 있습니다…</p>
          : rejected ? <p className="doc-block-note" role="note">{rejected}</p>
          : loadFailed ? <button className="mini" onClick={() => setReloadTick(n => n + 1)}>다시 불러오기</button>
          : <>
            {runs.length > 1 && <label className="site-pick doc-runs"><span>분석 실행</span>
              <select className="sel" value={analysis?.id ?? ''} onChange={e => setRunId(Number(e.target.value))}>{runs.map(run => <option key={run.id} value={run.id}>{runLabel(run)}</option>)}</select></label>}
            {analysis && <AnalysisStatus analysis={analysis} busy={busy} onRetry={() => void request(analysis.indicators, true)} />}
            {next
              ? <NextAnalysisRow next={next} frameworkName={props.frameworkName} busy={busy} onRequest={() => void request(next.definitions, false)} />
              : !analysis && <p className="muted">{props.frameworkName}에 분석할 미충족 기업 입력 항목이 없습니다.</p>}
          </>}
      </>}

      {doc && analysis && analysis.candidates.length > 0 && <CandidateReview key={analysis.id} {...props} analysis={analysis} fileName={doc.fileName} client={client} onSaved={onSaved} />}
    </section>
  );
}

/** 새 분석 요청. 이전 실행은 지우지 않고 목록에 남는다 */
function NextAnalysisRow({ next, frameworkName, busy, onRequest }: { next: NextAnalysis; frameworkName: string; busy: boolean; onRequest: () => void }) {
  if (next.kind === 'FIRST') return (
    <div className="doc-start">
      <span>{frameworkName}의 미충족 기업 입력 항목 {next.definitions.length}개를 이 문서에서 찾습니다.</span>
      <button className="primary sm" disabled={busy} onClick={onRequest}>{busy ? <Spinner /> : null}분석 요청</button>
    </div>);
  if (next.kind === 'SAME') return <div className="doc-next"><button className="linkbtn" disabled={busy} onClick={onRequest}>같은 항목으로 다시 요청</button></div>;
  return (
    <div className="doc-start doc-next">
      <span>{next.kind === 'NEW_ITEMS'
        ? `이 분석에 없는 ${frameworkName} 미충족 항목이 ${next.missing}개 있습니다.`
        : `분석 뒤에 항목 정의 ${next.changed}개가 바뀌었습니다.`} 이전 결과는 남습니다.</span>
      <button className="primary sm" disabled={busy} onClick={onRequest}>{busy ? <Spinner /> : null}지금 항목으로 새로 분석</button>
    </div>);
}

function AnalysisStatus({ analysis: a, busy, onRetry }: { analysis: DocumentAnalysis; busy: boolean; onRetry: () => void }) {
  const { total, done, failed } = unitSummary(a.units);
  const nameOf = (id: number) => a.indicators.find(i => i.id === id)?.name ?? `항목 ${id}`;
  const warnings = a.warnings.map(w => warningText(w, nameOf, failed.length > 0)).filter((w): w is string => !!w);
  return (
    <div className={`doc-status s-${a.status}`} role="status">
      <div className="doc-status-h"><i /><b>{STATUS_TEXT[a.status]}</b>
        {!isFinished(a) && <Spinner />}
        <span className="muted">{a.pageCount > 0 && `${a.pageCount}쪽`}{total > 0 && ` · 처리 단위 ${done}/${total}`} · 후보 {a.candidates.length}건{a.attempts > 1 && ` · ${a.attempts}회째 분석`}</span>
        {canRetry(a) && <button className="mini" disabled={busy} onClick={onRetry}>실패한 부분 다시 분석</button>}
      </div>
      {a.errorCode && !failed.length && !warnings.length && <p>{errorText(a.errorCode)}</p>}
      {failed.length > 0 && <ul className="doc-units">{failed.map((u, i) => (
        <li key={i}><b>{u.firstPage === u.lastPage ? `${u.firstPage}쪽` : `${u.firstPage}~${u.lastPage}쪽`}</b> · {UNIT_TEXT[u.status]} · {u.indicatorIds.map(nameOf).join(', ')}<br /><small>{errorText(u.errorCode)}</small></li>))}</ul>}
      {warnings.length > 0 && <ul className="doc-units">{warnings.map((w, i) => <li key={i}><small>{w}</small></li>)}</ul>}
    </div>
  );
}

function CandidateReview(props: Props & { analysis: DocumentAnalysis; fileName: string; client: DocumentAnalysisClient | null }) {
  const { analysis: a, rows } = props;
  const [excluded, setExcluded] = useState<Set<number>>(() => readExcluded(a.id));
  const [selected, setSelected] = useState<number>(a.candidates[0]?.ordinal ?? 0);
  const [filter, setFilter] = useState<'all' | CandidateState>('all');

  /** 이 문서를 첨부해 저장한 근거가 있는 항목이면 등록됨으로 본다(서버에 저장된 값 기준) */
  const stateOf = (c: AnalysisCandidate): CandidateState => {
    if (excluded.has(c.ordinal)) return 'excluded';
    const row = rows.find(r => r.indicatorId === c.indicatorId);
    return row?.evidence.some(e => e.origin === 'manual' && e.uploadId === a.uploadId) ? 'approved' : 'open';
  };
  const toggleExcluded = (ordinal: number) => setExcluded(prev => {
    const next = new Set(prev);
    if (next.has(ordinal)) next.delete(ordinal); else next.add(ordinal);
    writeExcluded(a.id, next);
    return next;
  });
  const groups = byIndicator(a).map(g => ({ ...g, candidates: g.candidates.filter(c => filter === 'all' || stateOf(c) === filter) })).filter(g => g.candidates.length > 0);
  const counts = { open: 0, approved: 0, excluded: 0 };
  a.candidates.forEach(c => { counts[stateOf(c)]++; });
  const current = a.candidates.find(c => c.ordinal === selected) ?? a.candidates[0];
  return (
    <>
      <h3 className="doc-h">후보 검토</h3>
      <div className="seg doc-filter" role="group" aria-label="검토 상태로 후보 필터">
        <button className={filter === 'all' ? 'on' : ''} aria-pressed={filter === 'all'} onClick={() => setFilter('all')}>전체 {a.candidates.length}</button>
        {(['open', 'approved', 'excluded'] as const).map(k => <button key={k} className={filter === k ? 'on' : ''} aria-pressed={filter === k} onClick={() => setFilter(k)}>{STATE_TEXT[k]} {counts[k]}</button>)}
      </div>
      <div className="doc-split">
        <div className="doc-candidates">
          {groups.length === 0 && <Empty icon="file" title="이 상태의 후보가 없습니다" desc="" />}
          {groups.map(g => (
            <div key={g.indicatorId} className="doc-group">
              <div className="doc-group-h"><b>{g.name}</b></div>
              {g.candidates.map(c => {
                const state = stateOf(c);
                return (
                  <button key={c.ordinal} className={`doc-row ${c.ordinal === current?.ordinal ? 'cur' : ''}`} aria-pressed={c.ordinal === current?.ordinal} onClick={() => setSelected(c.ordinal)}>
                    <span className="doc-row-t">{c.page}쪽 · {c.quote || c.visualEvidence[0]?.observation || '내용 없음'}</span>
                    <span className={`doc-state st-${state}`}><i />{STATE_TEXT[state]}</span>
                  </button>);
              })}
            </div>))}
        </div>
        {current && <CandidateDetail key={`${current.ordinal}:${current.indicatorId}`} {...props} c={current} state={stateOf(current)} onToggleExcluded={() => toggleExcluded(current.ordinal)} />}
      </div>
    </>
  );
}

function PagePreview({ url, page, regions }: { url: string; page: number; regions: number[][] }) {
  const [failed, setFailed] = useState(false);
  if (failed) return <p className="doc-problem">원문 쪽을 불러오지 못했습니다. 파일이 바뀌었거나 삭제됐을 수 있습니다.</p>;
  return (
    <div className="doc-page">
      <img src={url} alt={`원문 ${page}쪽`} onError={() => setFailed(true)} />
      {regions.map((r, i) => <span key={i} className="doc-region" style={{ left: `${r[0] * 100}%`, top: `${r[1] * 100}%`, width: `${(r[2] - r[0]) * 100}%`, height: `${(r[3] - r[1]) * 100}%` }} />)}
    </div>
  );
}

function RangeList({ ranges }: { ranges: VisualRange[] }) {
  return <ul className="doc-ranges">{ranges.map((r, i) => (
    <li key={i}><b>{r.metric}</b> {r.lowerBound}~{r.upperBound} {r.unit}{r.period ? ` · ${r.period}` : ''} · {r.page}쪽 · {RANGE_TEXT[r.status]}</li>))}</ul>;
}

function CandidateDetail({ c, state, analysis: a, fileName, client, rows, sites, scopeSiteId, orgId, corp, framework, frameworkName, fulfilled, total, onSaved, onOpenItem, onToggleExcluded }: Props & {
  c: AnalysisCandidate; state: CandidateState; analysis: DocumentAnalysis; fileName: string; client: DocumentAnalysisClient | null; onToggleExcluded: () => void;
}) {
  const ui = useUI();
  const row = rows.find(r => r.indicatorId === c.indicatorId);
  const definition = a.indicators.find(i => i.id === c.indicatorId);
  const inputType = row?.inputType ?? definition?.inputType ?? null;
  const siteScoped = row?.siteScoped ?? definition?.siteScoped ?? false;
  const [draft, setDraft] = useState<ApprovalDraft>(() => draftFrom(c, inputType, fileName));
  const [siteId, setSiteId] = useState<number | null>(scopeSiteId);
  const [confirmed, setConfirmed] = useState(false);
  const [saving, setSaving] = useState(false);
  const [showPage, setShowPage] = useState(false);
  const [result, setResult] = useState<{ before: number } | null>(null);
  const [rangePick, setRangePick] = useState<Set<number>>(new Set());
  const [replacing, setReplacing] = useState(false);
  const block = approvalBlock(c.statementKind);
  const actual = actualMeasurements(c);
  const existing = row?.evidence.find(e => e.origin === 'manual' && (siteScoped ? e.siteId === siteId : e.siteId == null));
  const site = sites.find(s => s.id === siteId);
  const number = inputType === 'number';
  const valid = !block && !!row && (!siteScoped || siteId != null) && (number ? validEvidenceNumber(draft.valueNum) : inputType === 'file' || !!draft.valueText.trim());
  const query = [orgId != null && !corp ? `org=${orgId}` : '', siteScoped && siteId != null ? `site=${siteId}` : ''].filter(Boolean).join('&');
  const approve = async () => {
    setSaving(true);
    try {
      await api.put(`/report/items/${c.indicatorId}/evidence${query ? `?${query}` : ''}`, {
        valueText: number ? null : draft.valueText.trim() || null,
        valueNum: number ? Number(draft.valueNum) : null,
        unit: number ? draft.unit.trim() || null : null,
        uploadId: a.uploadId,
      });
      setResult({ before: fulfilled });
      setConfirmed(false);
      setReplacing(false);
      ui.toast('근거로 등록했습니다');
      onSaved();
    } catch (e) { ui.fail(e); } finally { setSaving(false); }
  };
  const registerRanges = async () => {
    if (!client) return;
    setSaving(true);
    try {
      await client.registerRanges(a.id, c.ordinal, [...rangePick], siteScoped ? siteId : null);
      setRangePick(new Set());
      ui.toast('범위 근거를 등록했습니다. 대표 수치와 충족 판정은 바꾸지 않습니다.');
      onSaved();
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      if (code === 'PDF_ANALYSIS_DEFINITION_CHANGED' || code === 'PDF_ANALYSIS_VERSION_CHANGED') ui.toast('분석 뒤에 항목 정의나 분석 방식이 바뀌었습니다. 다시 분석해 주세요.');
      else ui.fail(e);
    } finally { setSaving(false); }
  };
  const openExplain = () => {
    if (!row) return;
    ui.openModal(<ExplainModal row={row} framework={frameworkName} orgQ={orgId != null && !corp ? `orgId=${orgId}` : ''} site={siteScoped && site ? { siteId: site.id, siteName: site.name } : undefined} onSaved={onSaved} />);
  };
  const usableRanges = c.visualRanges.map((r, i) => ({ r, i })).filter(x => x.r.status === 'OCR_MATCHED');
  return (
    <div className="doc-detail">
      <div className="doc-detail-h">
        <div><small className="muted">{definition?.framework ?? framework} {definition?.code}</small><h4>{definition?.name ?? `항목 ${c.indicatorId}`}</h4></div>
        <span className={`doc-state st-${state}`}><i />{STATE_TEXT[state]}</span>
      </div>

      <div className="doc-block">
        <div className="lbl">원문 <small>· {fileName} {c.page}쪽</small></div>
        {c.quote ? <blockquote className="rv-quote">{c.quote}</blockquote> : <p className="muted">이 후보에는 원문 인용이 없습니다. 쪽 이미지를 확인하세요.</p>}
        {client && <button className="linkbtn" aria-expanded={showPage} onClick={() => setShowPage(v => !v)}>{showPage ? '원문 쪽 닫기' : '원문 쪽 보기'}</button>}
        {showPage && client && <PagePreview url={client.pageUrl(a.id, c.page)} page={c.page} regions={c.ocrRegions} />}
      </div>

      <div className="doc-block">
        <div className="lbl">AI 제안 <small>· 사람이 확인하기 전입니다</small></div>
        <dl className="doc-facts">
          <div><dt>원문 성격</dt><dd>{STATEMENT_TEXT[c.statementKind]}</dd></div>
          <div><dt>기간</dt><dd>{c.period ?? '원문에서 확인 안 됨'}</dd></div>
          <div><dt>대상 범위</dt><dd>{c.scope ?? '원문에서 확인 안 됨'}</dd></div>
          {definition?.requirements && <div><dt>항목 요구 자료</dt><dd>{definition.requirements}</dd></div>}
        </dl>
        {c.measurements.length > 0 && <table className="tbl doc-measures">
          <thead><tr><th>항목</th><th className="r">값</th><th>단위</th><th>기간</th><th>구분</th></tr></thead>
          <tbody>{c.measurements.map((m, i) => (
            <tr key={i}><td>{m.metric}{m.aggregation && <small className="muted"><br />{m.aggregation}</small>}</td><td className="num r">{m.value}</td><td>{m.unit ?? '-'}</td><td>{m.period ?? '-'}</td><td>{MEASUREMENT_TEXT[m.kind]}</td></tr>))}</tbody>
        </table>}
        {c.visualEvidence.map((v, i) => <p key={i} className="doc-visual"><b>이미지 관찰</b> · {v.page}쪽 · 확인 전<br />{v.observation}{v.transcribedText && <><br /><small className="muted">읽은 글자: {v.transcribedText}</small></>}</p>)}
        {c.visualRanges.length > 0 && <RangeList ranges={c.visualRanges} />}
      </div>

      <div className="doc-block">
        <div className="lbl">내 확인</div>
        {block
          ? <><p className="doc-block-note" role="note">{block}</p>
            {corp && row && <button className="mini" onClick={openExplain}>사유로 기록</button>}</>
          : !row ? <p className="muted">{definition && definition.framework !== framework
            ? `${fwShort(definition.framework)} 항목입니다. 공시 기준을 ${fwShort(definition.framework)}로 바꾼 뒤 승인할 수 있습니다.`
            : '이 항목을 지금 공시 기준에서 찾을 수 없습니다. 분석 뒤에 항목이 바뀌었을 수 있습니다.'}</p>
          : !corp ? <p className="muted">공시 항목의 근거 입력은 기업 담당자가 합니다.</p>
          : state === 'approved' && !replacing ? <>
            <p className="doc-saved"><b>이 문서로 등록한 근거</b>{existing?.valueText ?? (existing?.valueNum != null ? `${existing.valueNum}${existing.unit ? ` ${existing.unit}` : ''}` : '파일 첨부')}</p>
            <button className="linkbtn" onClick={() => setReplacing(true)}>이 후보의 내용으로 바꾸기</button>
          </>
          : <>
            {c.statementKind === 'UNCLEAR' && <p className="doc-block-note" role="note">원문 성격이 불명확합니다. 실제 실적인지 확인한 뒤 승인하세요.</p>}
            {siteScoped
              ? <div className="field"><label htmlFor="docSite">등록할 사업장</label>
                <select className="sel" id="docSite" value={siteId ?? ''} onChange={e => setSiteId(e.target.value ? Number(e.target.value) : null)}>
                  <option value="">사업장 선택</option>{sites.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}</select></div>
              : <p className="muted doc-scope">기업 공통 근거로 등록합니다.{c.scope ? ` 원문 대상은 "${c.scope}"입니다. 기업 전체 자료로 볼 수 있는지 확인하세요.` : ''}</p>}
            {number
              ? <div className="row2"><div className="field"><label htmlFor="docNum">숫자 값</label>
                <input className="inp" id="docNum" inputMode="decimal" value={draft.valueNum} onChange={e => setDraft({ ...draft, valueNum: e.target.value })} />
                {actual.length > 1 && <small className="hint">실적 수치가 {actual.length}개입니다: {actual.map(m => `${m.metric} ${numericValue(m.value) || m.value}`).join(', ')}</small>}
                {!actual.length && <small className="hint">실적 수치를 찾지 못했습니다. 기준값 · 목표값을 실적으로 입력하지 마세요.</small>}</div>
                <div className="field"><label htmlFor="docUnit">단위</label><input className="inp" id="docUnit" maxLength={30} value={draft.unit} onChange={e => setDraft({ ...draft, unit: e.target.value })} /></div></div>
              : <div className="field"><label htmlFor="docText">근거 내용 {inputType === 'file' && <small>이 문서를 근거 파일로 첨부합니다</small>}</label>
                <textarea className="inp" id="docText" rows={4} value={draft.valueText} onChange={e => setDraft({ ...draft, valueText: e.target.value })} /></div>}
            {existing && <p className="doc-block-note" role="note">이미 입력한 근거가 있습니다{existing.valueText ? `: ${existing.valueText.slice(0, 60)}` : ''}. 승인하면 이 내용으로 바뀝니다.</p>}
            <label className="doc-confirm"><input type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} /><span>원문 {c.page}쪽과 값 · 기간 · 단위 · 범위를 확인했습니다</span></label>
            <div className="btns doc-actions">
              <button className="ghost" onClick={onToggleExcluded}>{state === 'excluded' ? '제외 취소' : '제외'}</button>
              <button className="primary" disabled={saving || !valid || !confirmed} onClick={() => void approve()}>{saving ? <Spinner /> : null}근거로 승인</button>
            </div>
            {state === 'excluded' && <small className="hint">제외 표시는 이 브라우저에만 저장됩니다.</small>}
          </>}
        {block && <div className="btns doc-actions"><button className="ghost" onClick={onToggleExcluded}>{state === 'excluded' ? '제외 취소' : '제외'}</button></div>}
        {!corp && usableRanges.length > 0 && <div className="doc-range-pick">
          <div className="lbl">범위 근거 등록</div>
          {usableRanges.map(({ r, i }) => <label key={i} className="doc-confirm"><input type="checkbox" checked={rangePick.has(i)} onChange={e => setRangePick(prev => { const next = new Set(prev); if (e.target.checked) next.add(i); else next.delete(i); return next; })} /><span>{r.metric} {r.lowerBound}~{r.upperBound} {r.unit}{r.period ? ` · ${r.period}` : ''}</span></label>)}
          <button className="mini" disabled={saving || !rangePick.size || (siteScoped && siteId == null)} onClick={() => void registerRanges()}>선택한 범위 등록</button>
          <small className="hint">범위 등록은 대표 수치와 충족 판정을 바꾸지 않습니다.</small>
        </div>}
      </div>

      {result && <div className="doc-result" role="status">
        <b>대응 현황 충족 {result.before} → {fulfilled} / {total}개</b>
        <span>{verificationNote(existing?.verification)}</span>
        <button className="linkbtn" onClick={() => onOpenItem(c.indicatorId)}>보고서에서 이 항목 보기</button>
      </div>}
    </div>
  );
}
