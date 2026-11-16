// AI 문서 분석 화면(/analyses/:id). 진행 중이든 끝났든 같은 화면이다:
// 왼쪽은 단계 · 쪽수 · 쪽 띠(후보가 나온 쪽 표시) · 고른 후보의 원문 쪽, 오른쪽은 찾은 후보와 근거 채우기.
// 분석은 서버가 맡아 하므로 이 화면을 떠나도 계속된다. 진행 막대는 실제로 끝난 쪽 수만 반영한다.
// 후보는 확인 전 제안이다. '근거 채우기'는 근거 입력 창에 초안만 넣고, 저장은 그 창의 저장 단추로 한다.

import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { api, ApiError, type IndicatorRow, type ReportSummary } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useBoundApi } from '../lib/useBoundApi';
import { validEvidenceNumber } from '../lib/evidenceInput';
import { useUI } from '../lib/ui';
import {
  byIndicator, candidateLabel, CHECK_TEXT, docai, draftFor, errorText, etaText, IMAGE_STATUS_TEXT, KIND_TEXT, MEASURE_TEXT, oneLine, STATUS_TEXT, working,
  type Box, type CandidateView, type Detail,
} from '../lib/docai';
import { fwShort } from '../lib/format';
import { fileUrl } from '../lib/materials';
import { InputModal } from '../components/Modals';
import { useJobs } from '../components/JobsDock';
import { Loading, Spinner } from '../components/Common';
import { Icon } from '../components/Icon';

export function DocAnalysis() {
  const { id } = useParams();
  return <DocAnalysisRun key={id} runId={Number(id)} />;
}

function DocAnalysisRun({ runId }: { runId: number }) {
  const nav = useNavigate();
  const jobs = useJobs();
  const { me } = useAuth();
  const consultant = me?.role === 'CONSULTANT';
  const [d, setD] = useState<Detail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const gate = useRef(0);
  const seenSent = useRef(false);

  const load = () => {
    const n = ++gate.current;
    return docai.detail(runId).then(x => {
      if (n === gate.current) { setD(x); setError(null); }
    }).catch(e => {
      if (n !== gate.current) return;
      if (e instanceof ApiError && [401, 403, 404].includes(e.status)) setD(null);
      setError(e instanceof Error ? e.message : '분석을 불러오지 못했습니다');
    });
  };
  useEffect(() => { load(); }, [runId]); // eslint-disable-line react-hooks/exhaustive-deps
  // 진행 중이거나 글자 대조가 남았으면 짧게 다시 읽는다(늦게 온 응답은 순번으로 버린다)
  const busy = !!d && (working(d.brief.status) || d.brief.ocrPending > 0 || d.brief.imageOnly > 0);
  useEffect(() => {
    if (!busy && (!consultant || !d)) return;
    const t = setInterval(load, busy ? 3000 : 15000);
    return () => clearInterval(t);
  }, [busy, consultant, !!d, runId]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => {
    if (d && (working(d.brief.status) || d.brief.ocrPending > 0 || d.brief.imageOnly > 0)) seenSent.current = false;
    if (!consultant && d && !working(d.brief.status) && d.brief.ocrPending === 0 && d.brief.imageOnly === 0 && !d.brief.seen && !seenSent.current) {
      seenSent.current = true;
      docai.seen(runId).then(() => jobs.refresh()).catch(() => {});
    }
  }, [consultant, d, runId]); // eslint-disable-line react-hooks/exhaustive-deps

  if (error && !d) return <div className="page"><Loading error={error} /></div>;
  if (!d) return <div className="page"><Loading cards={2} /></div>;
  const b = d.brief;
  const image = b.framework === 'OCR';
  return (
    <div className="page da">
      <div className="da-h">
        <div className="crumb"><Link to={`/materials/${b.materialId}`}>{b.siteName} · {b.title}</Link> › {image ? '이미지 글자 읽기' : 'AI 근거 찾기'}</div>
        <h1>{b.title}</h1>
        <p className="sub">{image ? b.fileName : `${fwShort(b.framework)} 미충족 ${d.indicators.length}개 항목`} · {b.createdAt.slice(0, 10)} 분석</p>
      </div>
      {image ? <ImageOcrBoard key={runId} d={d} onRetried={result => {
        gate.current++;
        setD(result);
        setError(null);
      }} />
        : <Board key={runId} d={d} reload={load} onLeave={() => (window.history.length > 1 ? nav(-1) : nav('/home'))} />}
    </div>
  );
}

function ImageOcrBoard({ d, onRetried }: { d: Detail; onRetried: (result: Detail) => void }) {
  const ui = useUI();
  const jobs = useJobs();
  const bound = useBoundApi();
  const [selected, setSelected] = useState(0);
  const [retrying, setRetrying] = useState(false);
  const { brief, imageBlocks } = d;
  const blocks = imageBlocks ?? [];
  const block = blocks[selected];
  const retry = async () => {
    setRetrying(true);
    try {
      const result = await docai.retry(brief.id, bound);
      bound.assertCurrent();
      setSelected(0);
      onRetried(result);
      jobs.refresh();
    } catch (e) { ui.fail(e); } finally { setRetrying(false); }
  };
  return <div className="da-board">
    <section className="card da-main">
      <div className="da-page-h"><b>원본 이미지</b>
        <a className="linkbtn" href={fileUrl(brief.fileId)} target="_blank" rel="noreferrer">원본 열기</a></div>
      <SourcePreview key={d.attempts} src={docai.pageUrl(brief.id, 1)} alt={`판독한 원본 이미지 ${brief.fileName}`} regions={block ? [block.region] : []} />
    </section>
    <section className="card da-main">
      <h2>읽은 글자</h2>
      <p role="status">{working(brief.status) && <Spinner />} {IMAGE_STATUS_TEXT[brief.status]}</p>
      {brief.errorCode && <p className="doc-problem" role="alert">{errorText(brief.errorCode)}</p>}
      {brief.status === 'FAILED' && <button className="mini" disabled={retrying} onClick={retry}>다시 읽기</button>}
      {blocks.length > 0 && <>
        <p className="muted">글자를 선택하면 원본 위치를 표시합니다.</p>
        <ol className="da-ocr-lines">{blocks.map((line, i) => <li key={i}>
          <button className="mini" aria-pressed={selected === i} onClick={() => setSelected(i)}>{line.text}</button>
        </li>)}</ol>
      </>}
    </section>
  </div>;
}

function Board({ d, reload, onLeave }: { d: Detail; reload: () => void; onLeave: () => void }) {
  const ui = useUI();
  const { me } = useAuth();
  const corp = me?.role === 'CORP';
  const consultant = me?.role === 'CONSULTANT';
  const b = d.brief;
  const run = working(b.status);
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => { if (!run) return; const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t); }, [run]);
  const groups = useMemo(() => byIndicator(d), [d]);
  const found = groups.filter(g => g.items.length > 0);
  const empty = groups.filter(g => g.items.length === 0);
  const all = found.flatMap(g => g.items);
  const [sel, setSel] = useState<number | null>(null);
  // 끝난 분석은 첫 후보를 골라 원문 쪽을 바로 보여 준다
  const current = all.find(c => c.ordinal === sel) ?? (run ? null : all[0]) ?? null;
  const hits = new Set(all.map(c => c.page));
  const unit = d.units.find(u => u.status === 'WAIT');
  const scan = d.pages.filter(p => p.kind === 'SCAN').length;
  const eta = etaText(b, now);
  // 실제로 처리를 마친 쪽 중 읽은 쪽(분석 중에 열어도 아직 안 읽은 쪽을 읽었다고 세지 않는다)
  const readable = Math.max(0, b.pagesDone - b.pagesFailed);
  const failedPages = d.pages.filter(p => p.ai === 'FAILED').map(p => p.page);
  const dismissed = d.candidates.filter(c => c.dismissed);
  const [retrying, setRetrying] = useState(false);
  const [showDismissed, setShowDismissed] = useState(false);
  const retry = async () => {
    setRetrying(true);
    try { await docai.retry(b.id); ui.toast('읽지 못한 쪽만 다시 분석합니다'); reload(); } catch (e) { ui.fail(e); } finally { setRetrying(false); }
  };
  const pickPage = (page: number) => { const c = all.find(x => x.page === page); if (c) setSel(c.ordinal); };
  const ocrStep = scan === 0 ? 'skip' : d.pages.some(p => p.ocr === 'QUEUED') ? 'now' : d.pages.some(p => p.ocr === 'DONE') ? 'done' : '';
  return (
    <div className="da-board">
      <section className="card da-main">
        <ol className="da-steps">
          <li className={b.phase === 'INSPECT' ? 'now' : 'done'}><i />파일 확인</li>
          <li className={b.phase === 'AI' && run ? 'now' : b.phase === 'INSPECT' ? '' : 'done'}><i />AI 가 항목 찾기 · 원문 대조</li>
          <li className={ocrStep}><i />스캔 쪽 글자 대조{scan === 0 && b.pageCount ? ' · 해당 없음' : ''}</li>
        </ol>
        <div className="da-big">
          <b className="num">{run ? `${b.pagesDone} / ${b.pageCount ?? '-'}쪽` : `${readable} / ${b.pageCount ?? '-'}쪽 읽음`}</b>
          <span>후보 {b.candidates}개</span>
          {b.needCheck > 0 && <span className="warn">확인 필요 {b.needCheck}건</span>}
          {b.imageOnly > 0 && <span>글자 대조 전 {b.imageOnly}건</span>}
        </div>
        <p className="da-eta">{run
          ? (b.phase === 'INSPECT' ? '파일을 확인하고 있어요' : eta ? `${eta} · 지금까지 처리한 속도 기준` : '처음 몇 쪽을 읽은 뒤 남은 시간을 알려 드려요')
          : STATUS_TEXT[b.status]}
          {!run && failedPages.length > 0 && <> · 읽지 못한 쪽 {failedPages.slice(0, 6).join(' · ')}{failedPages.length > 6 ? ' …' : ''}쪽
            {corp && <button className="mini" disabled={retrying} onClick={retry}>{retrying ? <Spinner /> : null}그 쪽만 다시</button>}</>}
        </p>
        {(b.status === 'FAILED' || b.status === 'INVALID_FILE' || b.status === 'PARTIAL') && b.errorCode && <p className="da-err">{errorText(b.errorCode)}</p>}
        <div className="da-strip" aria-label="쪽별 진행 · 후보가 나온 쪽을 누르면 그 후보로 갑니다">
          {d.pages.map(p => {
            const inUnit = unit && p.page >= unit.firstPage && p.page <= unit.lastPage && p.ai === 'WAIT';
            const cls = `pg ${p.ai === 'FAILED' ? 'fail' : p.ai === 'DONE' ? 'done' : inUnit ? 'ai' : p.kind === 'SCAN' ? 'scan' : 'wait'} ${hits.has(p.page) ? 'hit' : ''} ${p.ocr === 'DONE' ? 'ocr' : ''} ${current?.page === p.page ? 'sel' : ''}`;
            return hits.has(p.page)
              ? <button key={p.page} className={cls} onClick={() => pickPage(p.page)} aria-label={`${p.page}쪽 후보 보기${p.ai === 'FAILED' ? ' · 일부 읽지 못함' : ''}`}>{p.page}</button>
              : <span key={p.page} className={cls} data-hint={`${p.page}쪽${p.kind === 'SCAN' ? ' · 스캔 쪽' : ''}`}>{p.page}</span>;
          })}
          {d.pages.length === 0 && <span className="muted">파일을 확인하는 중입니다</span>}
        </div>
        <div className="da-legend">
          <span><i className="wait" />아직</span><span><i className="scan" />스캔 쪽</span><span><i className="ai" />AI 가 보는 중</span>
          <span><i className="done" />끝남</span><span><i className="hit" />후보 있음</span><span><i className="fail" />읽지 못함</span>
          {d.pages.some(p => p.ai === 'FAILED' && hits.has(p.page)) && <span><i className="fail hit" />읽지 못했지만 후보 있음</span>}
        </div>
        {run && <div className="da-leave"><span>이 화면을 떠나도 분석은 계속됩니다. {corp
          ? <>왼쪽 <b>작업</b>에서 언제든 다시 볼 수 있어요.</>
          : consultant ? <>문서 상세의 <b>분석 이력</b>에서 다시 볼 수 있어요.</>
            : <>이 분석 화면에서 진행 상황을 확인할 수 있어요.</>}</span>
          <button className="mini" onClick={onLeave}>다른 일 하기</button></div>}
        {current && <PageView key={`${b.id}:${current.page}`} runId={b.id} c={current} />}
      </section>

      <aside className="card da-side">
        <div className="da-side-h"><b>찾은 후보</b><small>{all.length}개</small></div>
        {all.length === 0 && <div className="da-side-empty">
          {dismissed.length > 0 && !run ? <><b>후보를 모두 뺐어요.</b><p>뺀 후보는 아래에서 되살릴 수 있습니다.</p></>
            : run ? <p>아직 찾은 후보가 없습니다. 찾는 대로 여기에 보입니다.</p>
              : b.status === 'NO_EVIDENCE' ? <><b>이 문서에서 근거를 찾지 못했어요.</b><p>다른 문서로 찾거나 근거를 직접 입력해 주세요.</p></>
                : <><b>{STATUS_TEXT[b.status]}</b><p>{errorText(b.errorCode)}</p></>}
        </div>}
        {found.map(g => (
          <div key={g.def.id} className="da-group">
            <div className="da-group-h"><b>{g.def.name}</b><span className="cnt">{g.items.length}</span></div>
            {g.items.map(c => c.ordinal === current?.ordinal
              ? <CandidateOpen key={c.ordinal} d={d} c={c} corp={corp} reload={reload} />
              : <button key={c.ordinal} className="da-row" onClick={() => setSel(c.ordinal)}>
                <i className={`dot ${dotOf(c)}`} /><span className="q">{candidateLabel(c)}</span><small>{c.page}쪽</small></button>)}
          </div>
        ))}
        {!run && empty.length > 0 && <details className="da-missing"><summary>이 문서에서 못 찾은 항목 {empty.length}개</summary>
          <small>{empty.map(g => g.def.name).join(' · ')}</small></details>}
        {dismissed.length > 0 && <div className="da-dismissed">
          <button className="linkbtn" onClick={() => setShowDismissed(v => !v)}>뺀 후보 {dismissed.length}개 {showDismissed ? '숨기기' : '보기'}</button>
          {showDismissed && dismissed.map(c => <div key={c.ordinal} className="da-row off"><span className="q">{c.page}쪽 · {d.indicators.find(i => i.id === c.indicatorId)?.name}</span>
            {corp && <button className="linkbtn" onClick={async () => { await docai.dismiss(b.id, c.ordinal, false).catch(ui.fail); reload(); }}>되살리기</button>}</div>)}
        </div>}
      </aside>
    </div>
  );
}

/** 후보 점 색: 확인 필요(다르게 읽음 · 대조 실패)는 주황, 대조 전은 회색, 나머지는 초록 */
const dotOf = (c: CandidateView) => (c.checkState === 'OCR_MISMATCH' || c.checkState === 'OCR_FAILED' ? 'warn' : c.checkState === 'IMAGE_ONLY' ? 'wait' : 'ok');

function PageView({ runId, c }: { runId: number; c: CandidateView }) {
  const regions = c.source === 'IMAGE' && !['OCR_MATCHED', 'OCR_NUMBERS', 'OCR_MISMATCH'].includes(c.checkState)
    ? [] : previewBoxes(c.regions);
  const approximate = c.source === 'IMAGE' && ['OCR_NUMBERS', 'OCR_MISMATCH'].includes(c.checkState) && regions.length > 0;
  return (
    <section className="da-page">
      <div className="da-page-h"><b>{c.page}쪽 원문</b><small>{CHECK_TEXT[c.checkState]}</small></div>
      {approximate && <p className="muted">비슷한 원문 위치를 표시했습니다. 다른 글자가 있는지 확인하세요.</p>}
      <SourcePreview src={docai.pageUrl(runId, c.page)} alt={`원문 ${c.page}쪽`} regions={regions} warn={c.checkState === 'OCR_MISMATCH'} />
    </section>
  );
}

const previewBoxes = (regions: Box[]) => regions.filter(r => Array.isArray(r) && r.length === 4
  && r[0] < r[2] && r[1] < r[3] && r.every(v => Number.isFinite(v) && v >= 0 && v <= 1));

function SourcePreview({ src, alt, regions, warn }: { src: string; alt: string; regions: Box[]; warn?: boolean }) {
  const [broken, setBroken] = useState(false);
  const boxes = previewBoxes(regions);
  if (broken) return <div className="da-page-err">원본 미리보기를 불러오지 못했어요.</div>;
  return <div className="da-page-img">
    <img src={src} alt={alt} onError={() => setBroken(true)} />
    {boxes.map((r, i) => <span key={i} aria-hidden="true" className={`box ${warn ? 'warn' : ''}`}
      style={{ left: `${r[0] * 100}%`, top: `${r[1] * 100}%`, width: `${(r[2] - r[0]) * 100}%`, height: `${(r[3] - r[1]) * 100}%` }} />)}
  </div>;
}

/** 근거로 넣기 전에 볼 판단 정보: 기간 · 대상, 측정값(값 · 단위 · 실측/목표 등), 범위 값. 없는 것은 줄을 만들지 않는다 */
function CandidateFacts({ c }: { c: CandidateView }) {
  const values = c.measurements.filter(m => m.value != null || m.kind !== 'ACTUAL');
  const shown = values.slice(0, 4);
  if (!c.period && !c.scope && values.length === 0 && c.ranges.length === 0) return null;
  return (
    <dl className="da-facts">
      {c.period && <><dt>기간</dt><dd>{c.period}</dd></>}
      {c.scope && <><dt>대상</dt><dd>{c.scope}</dd></>}
      {shown.length > 0 && <><dt>값</dt><dd>{shown.map((m, i) => <span key={i}>{m.metric} {m.value != null ? `${m.value}${m.unit ? ` ${m.unit}` : ''}` : ''}<em>{MEASURE_TEXT[m.kind]}</em></span>)}
        {values.length > shown.length && <span className="more">외 {values.length - shown.length}개</span>}</dd></>}
      {c.ranges.length > 0 && <><dt>범위</dt><dd>{c.ranges.map((r, i) => <span key={i}>{r.metric} {String(r.lowerBound)}~{String(r.upperBound)} {r.unit}</span>)}</dd></>}
    </dl>
  );
}

/** 고른 후보: 인용(3줄까지) · 믿을 수 있는지 한 줄 · 근거 채우기. 이유 · 나머지 메모는 접어 둔다 */
function CandidateOpen({ d, c, corp, reload }: { d: Detail; c: CandidateView; corp: boolean; reload: () => void }) {
  const ui = useUI();
  const { me } = useAuth();
  const consultant = me?.role === 'CONSULTANT';
  const def = d.indicators.find(i => i.id === c.indicatorId);
  const draft = draftFor(c, def, d.brief.title);
  const [opening, setOpening] = useState(false);
  const [full, setFull] = useState(false);
  // 인용이 3줄을 실제로 넘을 때만 '원문 더 보기'를 둔다(글자 수가 아니라 그려진 높이로 판단)
  const quoteRef = useRef<HTMLSpanElement>(null);
  const [clipped, setClipped] = useState(false);
  useLayoutEffect(() => {
    const el = quoteRef.current;
    if (el && !full) setClipped(el.scrollHeight > el.clientHeight + 1);
  }, [c.ordinal, c.quote, full]);
  // 스캔 쪽 후보는 범위 값이 늘 한 값 칸에서 빠져 같은 문장이 모든 후보에 붙는다. 원문 인용에 값이 있으니 보이지 않는다
  const notes = (c.source === 'IMAGE' ? c.reviewNotes.filter(n => !n.startsWith('일부 측정값 · 기간 · 대상은 원문에서 확인되지 않아')) : c.reviewNotes);
  // 가장 먼저 볼 메모: 글자 인식 대조에서 나온 것(어느 숫자를 볼지)이 있으면 그것, 없으면 첫 메모
  const lead = notes.find(n => n.startsWith('글자 인식') || n.startsWith('숫자는')) ?? notes[0];
  const rest = notes.filter(n => n !== lead);
  const quote = oneLine(c.quote);
  // 문장 후보는 이름이 곧 인용 첫머리라, 펼쳤을 때는 이름 대신 쪽만 적어 같은 문장을 두 번 보이지 않는다
  const label = candidateLabel(c);
  const heading = quote.replace(/^[\s○●□■▣◦·\-–]+/, '').startsWith(label.slice(0, 24)) ? `${c.page}쪽 인용` : label;
  const canApprove = ['SUCCEEDED', 'PARTIAL'].includes(d.brief.status) && c.statementKind === 'DOCUMENTED' && !!quote && c.quote.length <= 5000
    && d.pages.some(p => p.page === c.page && p.ai === 'DONE') && !!def?.siteScoped
    && ['TEXT_MATCHED', 'OCR_MATCHED'].includes(c.checkState)
    && (def.inputType !== 'number' || (validEvidenceNumber(draft?.number ?? '') && c.measurements.length === 1
      && c.measurements[0].kind === 'ACTUAL' && (c.measurements[0].unit?.length ?? 0) <= 30));
  const importDraft = async () => {
    setOpening(true);
    try {
      // 근거 입력 창은 보고서의 근거항목 정의 · 현재 근거를 쓴다(그 사업장 기준)
      const r = await api.get<ReportSummary>(`/reports/summary?framework=${encodeURIComponent(d.brief.framework)}&scopeSiteId=${d.brief.siteId}`);
      const row: IndicatorRow | undefined = r.indicators.find(x => x.indicatorId === c.indicatorId);
      if (!row) return ui.toast('이 항목을 보고서에서 찾지 못했습니다');
      const site = row.siteScoped ? { siteId: d.brief.siteId, siteName: d.brief.siteName } : null;
      ui.openModal(<InputModal row={row} framework={fwShort(d.brief.framework)} site={site} draft={draft} doc={{ fileId: d.brief.fileId, page: c.page, title: d.brief.title }} onSaved={() => {}} />);
    } catch (e) { ui.fail(e); } finally { setOpening(false); }
  };
  return (
    <div className="da-open">
      <div className="da-open-h"><i className={`dot ${dotOf(c)}`} /><b>{heading}</b><small>{c.page}쪽</small></div>
      <blockquote className="da-open-q"><span ref={quoteRef} className={full ? 'full' : clipped ? 'fade' : ''}>“{quote}”</span></blockquote>
      {(clipped || full) && <button className="da-q-more" aria-expanded={full} onClick={() => setFull(v => !v)}>
        {full ? '접기' : '원문 더 보기'}<Icon name="chevron" size={14} /></button>}
      <p className={`da-trust ${dotOf(c)}`}>{CHECK_TEXT[c.checkState]}{c.statementKind !== 'DOCUMENTED' ? ` · ${KIND_TEXT[c.statementKind]}` : ''}</p>
      <CandidateFacts c={c} />
      {lead && <p className="da-lead">{lead}</p>}
      {(rest.length > 0 || c.reason || c.ocrReading) && <details className="da-more"><summary>메모 더 보기</summary>
        {c.ocrReading && <p><b>글자 인식은 이렇게 읽었어요</b> {c.ocrReading}</p>}
        {rest.map((n, i) => <p key={i}>{n}</p>)}
        {c.reason && <p><b>AI 가 고른 이유</b> {c.reason}</p>}
      </details>}
      {c.approvedAt && <p className="note" role="status">공시 근거로 승인됨</p>}
      {consultant && !c.approvedAt && (def?.siteScoped === false
        ? <p className="note">기업 전체 항목은 기업 담당자가 원문을 확인한 뒤 보고서에서 근거를 입력해야 합니다.</p>
        : canApprove
        ? <button className="primary sm" onClick={() => ui.openModal(<CandidateApproval d={d} c={c} reload={reload} />)}>공시 근거 승인</button>
        : <p className="note">분석이 끝나고 원문과 대조된 실적 후보를 승인할 수 있습니다. 숫자 항목은 단일 실측값이 필요합니다.</p>)}
      {corp && def?.saveBlocked && <p className="note" role="note">{def.saveBlocked}</p>}
      {corp && <div className="btns left">
        <button className="primary sm" disabled={!draft || opening || !!def?.saveBlocked} onClick={importDraft}>{opening ? <Spinner /> : null}근거 채우기</button>
        <button className="ghost sm" onClick={async () => { await docai.dismiss(d.brief.id, c.ordinal, true).catch(ui.fail); reload(); }}>빼기</button>
      </div>}
    </div>
  );
}

function CandidateApproval({ d, c, reload }: { d: Detail; c: CandidateView; reload: () => void }) {
  const ui = useUI();
  const api = useBoundApi();
  const [saving, setSaving] = useState(false);
  const save = async () => {
    setSaving(true);
    try {
      await api.post(`/analyses/${d.brief.id}/candidates/${c.ordinal}/approve`);
      api.assertCurrent();
      ui.closeModal();
      ui.toast('공시 근거로 승인했습니다');
      reload();
    } catch (e) { ui.fail(e); } finally { setSaving(false); }
  };
  const def = d.indicators.find(i => i.id === c.indicatorId);
  return <>
    <h3>공시 근거 승인</h3>
    <p className="s">{d.brief.siteName} · {def?.name} · {d.brief.fileName} {c.page}쪽</p>
    <p>{def?.inputType === 'number' ? `${c.measurements[0].value} ${c.measurements[0].unit ?? ''}` : c.quote}</p>
    <p className="note">이 후보를 해당 사업장의 공시 근거로 등록합니다. 이미 입력된 근거는 그대로 둡니다.</p>
    <div className="btns">
      <button className="ghost" disabled={saving} onClick={ui.closeModal}>취소</button>
      <button className="primary" disabled={saving} onClick={save}>{saving && <Spinner />}근거 승인</button>
    </div>
  </>;
}
