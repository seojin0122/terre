// AI 문서 분석 요청: ① 어느 문서에서 찾을지 고르기(보고서 항목에서 들어올 때) ② 한 장 요약으로 확인하고 맡기기.
// 분석은 사용자가 '분석 맡기기'를 눌렀을 때만 시작한다(파일을 올리기만 해서는 시작하지 않는다).

import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router';
import { api, type Framework } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useUI } from '../lib/ui';
import { useBoundApi } from '../lib/useBoundApi';
import { docai, IMAGE_STATUS_TEXT, isOcrImage, leadFramework, STATUS_TEXT, type Brief, type DocSource, type PagesInfo } from '../lib/docai';
import { fileSize } from '../lib/materials';
import { fwShort } from '../lib/format';
import { useJobs } from './JobsDock';
import { Icon } from './Icon';
import { Spinner } from './Common';

const KIND_NAME = { DOCUMENT: '문서', POST_EIA: '사후환경영향조사' } as const;

/** 보고서 항목에서: 사업장 문서 중 하나를 고른다. 없으면 문서 올리기로 보낸다 */
export function DocPickerModal({ siteId, siteName, framework }: { siteId: number | null; siteName?: string | null; framework: string }) {
  const ui = useUI();
  const nav = useNavigate();
  const [list, setList] = useState<DocSource[] | null>(null);
  const [pick, setPick] = useState<DocSource | null>(null);
  useEffect(() => { docai.sources(siteId).then(l => { setList(l); setPick(l[0] ?? null); }).catch(e => { ui.fail(e); setList([]); }); }, [siteId]); // eslint-disable-line react-hooks/exhaustive-deps
  const upload = () => { ui.closeModal(); nav(`/materials?${siteId ? `site=${siteId}&` : ''}add=DOCUMENT`); };
  return (
    <div className="dr">
      <h3>어느 문서에서 찾을까요?</h3>
      <p className="s">{siteName ? `${siteName}에 올린 문서입니다. ` : '사업장에 올린 문서입니다. '}고른 문서에서 이 항목과 다른 미충족 항목의 근거를 함께 찾습니다.</p>
      {!list ? <p className="muted"><Spinner /> 문서 목록을 불러오는 중</p> : <div className="dr-list">
        {list.map(s => (
          <button key={s.fileId} className={`dr-pick ${pick?.fileId === s.fileId ? 'sel' : ''}`} onClick={() => setPick(s)} aria-pressed={pick?.fileId === s.fileId}>
            <span className="fi">PDF</span>
            <span className="t"><b>{s.title}</b>
              <small>{!siteId && `${s.siteName} · `}{KIND_NAME[s.kind]} · {fileSize(s.sizeBytes)}{s.lastStatus ? ` · ${STATUS_TEXT[s.lastStatus]}` : ' · 아직 분석 안 함'}</small></span>
          </button>
        ))}
        <button className="dr-pick add" onClick={upload}><span className="fi"><Icon name="plus" size={16} /></span>
          <span className="t"><b>새 문서 올리기</b><small>PDF · 500MB · 500쪽까지</small></span></button>
      </div>}
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>닫기</button>
        <button className="primary ai" disabled={!pick} onClick={() => pick && ui.openModal(<RequestModal source={pick} framework={framework} />)}>다음</button></div>
    </div>
  );
}

/** 사업장 문서 화면: 고른 문서의 AI 근거 찾기(지난 분석 · 맡기기). IBAT · WWF BRF 는 이유를 적고 단추를 두지 않는다 */
export function MaterialAiPanel({ materialId, kind, siteId, readOnly = false, fileIds }: {
  materialId: number; kind: string; siteId: number; readOnly?: boolean; fileIds?: number[];
}) {
  const ui = useUI();
  const nav = useNavigate();
  const { me } = useAuth();
  const consultant = me?.role === 'CONSULTANT';
  const [files, setFiles] = useState<DocSource[]>([]);
  const [fileId, setFileId] = useState<number | null>(null);
  const source = files.find(s => s.fileId === fileId) ?? files[0] ?? null;
  const [runs, setRuns] = useState<Brief[]>([]);
  const [historyError, setHistoryError] = useState(false);
  const [historyVersion, setHistoryVersion] = useState(0);
  const shownRuns = fileIds == null ? runs : runs.filter(r => fileIds.includes(r.fileId));
  const analyzable = kind === 'DOCUMENT' || kind === 'POST_EIA';
  useEffect(() => {
    if (!analyzable) return;
    let live = true;
    if (!readOnly) docai.sources(siteId, !consultant).then(l => { if (live) setFiles(l.filter(s => s.materialId === materialId)); }).catch(() => {});
    api.get<Brief[]>(`/materials/${materialId}/analyses`).then(rows => {
      if (live) { setRuns(rows); setHistoryError(false); }
    }).catch(() => { if (live) setHistoryError(true); });
    return () => { live = false; };
  }, [materialId, siteId, analyzable, readOnly, historyVersion, consultant]);
  if (!analyzable) {
    return <section className="card ai-panel off"><Icon name="alert" size={16} /><span>열람용 유료 자료라 AI 로 보내지 않습니다. 추출값은 아래에서 원본과 대조해 확인하세요.</span></section>;
  }
  const lead = leadFramework(me?.frameworks);
  const image = isOcrImage(source?.mime);
  return (
    <section className="card ai-panel">
      <div className="ai-panel-h">
        <span className="ai-label"><Icon name="sparkle" size={14} />{readOnly ? '문서 분석 이력' : image ? '이미지 글자 읽기' : 'AI 근거 찾기'}</span>
        {!readOnly && files.length > 1 && <select className="inp sm" aria-label="분석할 파일" value={source?.fileId ?? ''} onChange={e => setFileId(Number(e.target.value))}>
          {files.map(f => <option key={f.fileId} value={f.fileId}>{f.fileName}</option>)}</select>}
        {!readOnly && (source ? <button className={kind === 'POST_EIA' ? 'mini' : 'primary sm ai'} onClick={() => ui.openModal(<RequestModal source={source} framework={lead} />)}>
          {image ? '글자 읽기' : kind === 'POST_EIA' ? 'AI 로 근거 후보 찾기(선택)' : '이 문서에서 근거 찾기'}</button>
          : <small className="muted">분석할 수 있는 원본이 없습니다</small>)}
      </div>
      {kind === 'POST_EIA' && <p className="muted small">요약표 직접 입력이 기본입니다. AI 는 고를 때만 쓰고, 결과를 요약표에 자동으로 옮기지 않습니다.</p>}
      {/* 분석 이력: 누르면 그 분석의 진행 화면(끝난 상태)이 열리고, 거기서 후보로 근거를 채운다 */}
      {historyError && <p className="note" role="alert">분석 이력을 불러오지 못했습니다. <button className="linkbtn" onClick={() => setHistoryVersion(v => v + 1)}>다시 불러오기</button></p>}
      {shownRuns.length > 0 && <div className="ai-history"><b>분석 이력</b>
        <ul className="ai-runs">{shownRuns.map(r => (
          <li key={r.id}><button className="ai-run" onClick={() => nav(`/analyses/${r.id}`)}>
            <span className="d">{r.createdAt.slice(0, 16)}</span>
            <span className="t">{r.framework === 'OCR' ? IMAGE_STATUS_TEXT[r.status] : `${fwShort(r.framework)} · ${STATUS_TEXT[r.status]}`} · {r.fileName}</span>
            <span className="n">{r.candidates ? `후보 ${r.candidates}개` : ''}{r.pageCount ? `${r.candidates ? ' · ' : ''}${r.pageCount}쪽` : ''}</span>
            <span className="go" aria-hidden="true">›</span></button></li>
        ))}</ul></div>}
    </section>
  );
}

/** 한 장 요약: 읽을 쪽 · 찾을 항목 · 남은 시간 안내 · 외부 AI 전송. 단추 하나로 맡긴다 */
export function RequestModal({ source, framework }: { source: DocSource; framework: string }) {
  return isOcrImage(source.mime) ? <ImageRequest source={source} /> : <PdfRequest source={source} framework={framework} />;
}

function ImageRequest({ source }: { source: DocSource }) {
  const ui = useUI();
  const nav = useNavigate();
  const jobs = useJobs();
  const bound = useBoundApi();
  const [busy, setBusy] = useState(false);
  const go = async () => {
    setBusy(true);
    try {
      const result = await docai.request(source.materialId, null, undefined, source.fileId, bound);
      bound.assertCurrent();
      ui.closeModal();
      jobs.refresh();
      nav(`/analyses/${result.brief.id}`);
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return <div className="dr">
    <h3>이미지의 글자를 읽을까요?</h3>
    <p className="s">{source.fileName} · {fileSize(source.sizeBytes)}</p>
    <p>원본 이미지와 판독한 글자 위치를 함께 확인할 수 있습니다.</p>
    <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
      <button className="primary ai" disabled={busy} onClick={go}>{busy && <Spinner />}글자 읽기 맡기기</button></div>
  </div>;
}

function PdfRequest({ source, framework: initial }: { source: DocSource; framework: string }) {
  const ui = useUI();
  const nav = useNavigate();
  const jobs = useJobs();
  const { me } = useAuth();
  const consultant = me?.role === 'CONSULTANT';
  const [fws, setFws] = useState<Pick<Framework, 'code'>[]>([]);
  const [framework, setFramework] = useState(consultant ? '' : initial);
  const [frameworkError, setFrameworkError] = useState(false);
  const [info, setInfo] = useState<PagesInfo | null>(null);
  const [targetResult, setTargetResult] = useState<{ framework: string; rows: { id: number; code: string; name: string }[] } | null>(null);
  const targets = targetResult?.framework === framework ? targetResult.rows : null;
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    let live = true;
    const path = consultant ? `/materials/${source.materialId}/analysis-frameworks` : '/frameworks';
    api.get<Pick<Framework, 'code'>[]>(path).then(all => {
      if (!live) return;
      setFws(consultant ? all : all.filter(f => me?.frameworks.includes(f.code)));
      if (consultant) {
        if (all.length) setFramework(leadFramework(all.map(f => f.code)));
        else setFrameworkError(true);
      }
    }).catch(() => { if (live && consultant) setFrameworkError(true); });
    return () => { live = false; };
  }, [me, consultant, source.materialId]);
  useEffect(() => { docai.pagesInfo(source.materialId, source.fileId).then(setInfo).catch(() => setInfo({ pageCount: 0, textPages: 0, scanPages: 0, errorCode: 'UNKNOWN' })); }, [source.materialId, source.fileId]);
  useEffect(() => {
    if (!framework) return;
    let live = true;
    api.get<{ id: number; code: string; name: string }[]>(`/materials/${source.materialId}/analysis-targets?framework=${encodeURIComponent(framework)}`)
      .then(rows => { if (live) setTargetResult({ framework, rows }); }).catch(() => { if (live) setTargetResult({ framework, rows: [] }); });
    return () => { live = false; };
  }, [source.materialId, framework]);
  const go = async () => {
    setBusy(true);
    try {
      const d = await docai.request(source.materialId, framework, undefined, source.fileId);
      ui.closeModal();
      jobs.refresh();
      nav(`/analyses/${d.brief.id}`);
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  const fileProblem = info?.errorCode && info.errorCode !== 'UNKNOWN';
  return (
    <div className="dr">
      <div className="ai-label"><Icon name="sparkle" size={14} />AI 근거 찾기</div>
      <h3>{source.title.replace(/\.pdf$/i, '')}에서 근거를 찾을게요</h3>
      <p className="s">{consultant ? '찾은 근거 후보와 원문 쪽을 확인할 수 있습니다.' : '찾은 내용은 후보로만 보여 드리고, 확인하신 것만 근거에 넣습니다.'}</p>
      <div className="dr-sum">
        <div><b className="num">{info ? (info.pageCount || '-') : <Spinner />}<em>쪽</em></b><span>읽을 쪽</span>
          <small>{info && info.scanPages > 0 ? `스캔 쪽 ${info.scanPages}개는 그림으로 읽고, 글자 인식으로 따로 대조합니다` : info ? '모두 글자가 있는 쪽입니다' : ''}</small></div>
        <div><b className="num">{targets ? targets.length : frameworkError ? '-' : <Spinner />}<em>개</em></b><span>찾을 항목</span>
          <small>{framework ? `${fwShort(framework)} 미충족 항목` : '기업 공시 기준'}{fws.length > 1 && <> · <select className="fw-sel" value={framework} onChange={e => setFramework(e.target.value)} aria-label="공시 기준">
            {fws.map(f => <option key={f.code} value={f.code}>{fwShort(f.code)}</option>)}</select></>}</small></div>
        <div><b className="sm">처음 몇 쪽<br />읽은 뒤</b><span>남은 시간 안내</span><small>미리 짐작한 시간은 쓰지 않습니다</small></div>
      </div>
      {targets && targets.length > 0 && <details className="dr-targets"><summary>찾을 항목 {targets.length}개 보기</summary>
        <div className="chips">{targets.map(t => <span key={t.id} data-hint={t.code}>{t.name}</span>)}</div></details>}
      {fileProblem && <div className="notebox warn" role="alert">이 파일은 분석할 수 없어요({info?.errorCode}). 파일을 확인해 주세요.</div>}
      {frameworkError && <p className="note" role="alert">분석에 사용할 기업 공시 기준을 확인할 수 없습니다.</p>}
      {source.kind === 'POST_EIA' && <div className="dr-send"><Icon name="alert" size={16} /><span>사후환경영향조사는 요약표 직접 입력이 기본입니다. AI 분석은 요청할 때만 하고, 결과를 요약표에 자동으로 옮기지 않습니다. 주변 농도 값은 배출량 근거로 쓰지 않습니다.</span></div>}
      <div className="dr-send"><Icon name="alert" size={16} /><span>문서 글자와 일부 쪽 그림이 <b>SSAFY GMS(외부 AI)</b>로 전송됩니다. 저장하지 않도록 요청하지만, 외부로 나가면 안 되는 문서라면 분석하지 마세요.</span></div>
      <div className="dr-foot"><span className="muted">{consultant ? '다른 메뉴를 사용한 뒤 문서의 분석 이력에서 다시 확인할 수 있습니다.' : '맡겨 두고 다른 메뉴를 써도 됩니다. 끝나면 알려 드려요.'}</span>
        <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
          <button className="primary ai" disabled={busy || !targets?.length || !!fileProblem} onClick={go}>{busy ? <Spinner /> : null}분석 맡기기</button></div></div>
      {targets && targets.length === 0 && <p className="muted">이 사업장 기준으로 찾을 미충족 항목이 없습니다.</p>}
    </div>
  );
}
