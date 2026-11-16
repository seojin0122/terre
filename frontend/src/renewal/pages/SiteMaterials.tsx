// 사업장 자료: 고객사가 올린 사후환경영향조사 · IBAT · WWF BRF 보고서를 사업장에 연결하고, 원본과 이어진 값을 확인한다.
// 원본 등록 · 추출 결과 · 사용자가 확인한 결과를 나눠 보여 준다. 올린 자료는 진단 결과와 대응률을 바꾸지 않는다.
// 기업 담당자가 등록하고, 컨설턴트는 담당 프로젝트에 공유된 문서를 읽는다.

import { useEffect, useState, type DragEvent, type SetStateAction } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router';
import { api, ApiError, type Site, type SiteNearby } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { useUI } from '../lib/ui';
import { PageHead } from '../layout/Shell';
import { Empty, Loading, Spinner } from '../components/Common';
import { Icon } from '../components/Icon';
import { SitePicker, useSites } from '../components/SitePicker';
import { MaterialAiPanel, RequestModal } from '../components/DocRequest';
import { docai, IMAGE_STATUS_TEXT, isOcrImage, leadFramework, type RunStatus } from '../lib/docai';
import { useAuth } from '../lib/auth';
import { useBoundApi } from '../lib/useBoundApi';
import { FileAnalysisHistory } from '../components/FileAnalysisHistory';
import { DocumentConnections } from '../components/DocumentConnections';
import { documentRevision } from '../lib/evidenceDocuments';
import { siteDocumentTargetMatches } from '../lib/siteDocuments';
import {
  CRITERION_TEXT, fileSize, fileUrl, ibatSpeciesText, KIND_NAME, KINDS, missingParts, referenceText, REVIEW_TEXT, ROLE_TEXT, STATUS_TEXT, SURVEY_ITEMS, uploadFile, VALUE_STATE_TEXT, valueText,
  type CriterionMet, type FileRole, type MaterialDetail, type MaterialFile, type MaterialKind, type MaterialStatus, type MaterialSummary, type MaterialValue,
  type RegisterResult, type SurveyRow, type UploadProgress, type UploadState, type ValueSource, type ValueState,
} from '../lib/materials';

/** 목록에 붙이는 지난 AI 분석 상태(짧게) */
const LAST_TEXT: Record<RunStatus, string> = {
  QUEUED: '분석 대기', RUNNING: '분석 중', SUCCEEDED: '후보 찾음', NO_EVIDENCE: '근거 없음', PARTIAL: '일부 쪽 실패', FAILED: '분석 실패', INVALID_FILE: '분석 불가',
};

export function SiteMaterials() {
  const { list, sites, site, choose } = useSites();
  const [sp] = useSearchParams();
  if (!list.data) return <Loading cards={2} error={list.error} />;
  // 등록 직후에는 기업과 사업장이 모두 지정된다. 기본 선택으로 다른 사업장의 첨부 창을 열지 않는다.
  if (sp.get('add') === 'DOCUMENT' && sp.has('org') && (site?.id !== Number(sp.get('site')) || site?.orgId !== Number(sp.get('org')))) return (
    <div className="page"><PageHead title="사업장 문서" />
      <section className="card"><Empty icon="site" title="등록한 사업장을 확인할 수 없습니다"
        action={<Link className="primary sm" to="/map">지도 보기</Link>} /></section></div>
  );
  if (!site) return (
    <div className="page"><PageHead title="사업장 문서" />
      <section className="card"><Empty icon="site" title="등록된 사업장이 없습니다" desc="지도에서 사업장을 등록한 뒤 자료를 연결할 수 있습니다."
        action={<Link className="primary sm" to="/map">지도 보기</Link>} /></section></div>
  );
  return (
    <div className="page material-page">
      <PageHead title="사업장 문서" desc="사업장에 올린 보고서 · 조사 자료입니다. 문서에서 AI 로 공시 근거 후보를 찾을 수 있고, 올린 자료는 진단 결과와 대응률을 바꾸지 않습니다."
        right={<SitePicker sites={sites} site={site} onChoose={choose} />} />
      <MaterialsFor key={site.id} site={site} />
    </div>
  );
}

/** 목록 · 머리말에 보일 이름: 일반 문서는 제목(없으면 기준), 다른 종류는 기준 시점 */
export const materialName = (m: Pick<MaterialSummary, 'kind' | 'title' | 'reportYear' | 'surveyRound' | 'referenceDate'>) =>
  m.kind === 'DOCUMENT' && m.title ? m.title : referenceText(m);

const STATE_CLASS: Record<MaterialStatus, string> = { REGISTERED: 'st-open', EXTRACTED: 'st-open', EXTRACT_FAILED: 'st-fail', MANUAL: 'st-open' };

function MaterialsFor({ site }: { site: Site }) {
  const ui = useUI();
  const [sp, setSp] = useSearchParams();
  const kindParam = sp.get('kind') as MaterialKind | null;
  const addParam = sp.get('add') as MaterialKind | null;
  const kind: MaterialKind = addParam && KINDS.includes(addParam) ? addParam : kindParam && KINDS.includes(kindParam) ? kindParam : 'DOCUMENT';
  const list = useLoad(() => api.get<MaterialSummary[]>(`/sites/${site.id}/materials`), [site.id]);
  // 문서는 연도보다 파일 이름이 알아보기 쉽다
  const docs = useLoad(() => docai.sources(site.id, true), [site.id, list.data]);
  const src = (id: number) => docs.data?.find(s => s.materialId === id);
  const { me } = useAuth();
  const nav = useNavigate();
  const lead = leadFramework(me?.frameworks);
  const rows = (list.data ?? []).filter(m => m.kind === kind);
  const count = (k: MaterialKind) => (list.data ?? []).filter(m => m.kind === k).length;
  const setKind = (k: MaterialKind) => setSp(p => { p.set('kind', k); return p; });
  // 올리고 나면 그 문서의 전용 화면으로 들어간다
  const register = () => ui.openModal(<RegisterModal kind={kind} site={site} onDone={r => {
    const id = r.material.summary?.id;
    if (id != null) nav(`/materials/${id}`); else list.reload();
  }} />);
  // 사업장 등록 또는 보고서에서 문서 올리기를 선택하면 등록 창을 바로 연다.
  // 주소에 적힌 사업장 · 기업이 지금 고른 사업장과 다르면(삭제 · 다른 기업) 다른 사업장에 대신 열지 않는다
  useEffect(() => {
    if (!addParam || !KINDS.includes(addParam)) return;
    setSp(p => { p.delete('add'); p.set('kind', addParam); return p; }, { replace: true });
    if (!siteDocumentTargetMatches(site, sp)) {
      ui.toast('지정한 사업장을 찾을 수 없습니다. 사업장을 다시 고르세요.');
      return;
    }
    register();
    if (sp.has('org')) return ui.closeModal;
  }, []); // eslint-disable-line react-hooks/exhaustive-deps
  return (
    <>
      <div className="seg material-kinds" role="group" aria-label="자료 종류">
        {KINDS.map(k => <button key={k} className={k === kind ? 'on' : ''} aria-pressed={k === kind} onClick={() => setKind(k)}>{KIND_NAME[k]} {count(k)}</button>)}
      </div>
      {!list.data ? <Loading cards={1} error={list.error} /> : (
        <section className="card">
          <div className="card-h"><h2>{KIND_NAME[kind]}</h2><button className="primary sm" onClick={register}>문서 올리기</button></div>
          {rows.length === 0
            ? <Empty icon="file" title={`${site.name}에 등록한 ${KIND_NAME[kind]} 자료가 없습니다`} desc="" />
            : <ul className="doc-list">{rows.map(m => (
              <li key={m.id} className="doc-li"><Link to={`/materials/${m.id}`} className="doc-row">
                <span className="material-row"><b>{materialName(m)}</b>
                  <small className="muted">{m.fileCount}개 파일 · {fileSize(m.sizeBytes)}{src(m.id)?.lastStatus ? ` · ${isOcrImage(src(m.id)?.mime) ? IMAGE_STATUS_TEXT[src(m.id)!.lastStatus!] : `AI ${LAST_TEXT[src(m.id)!.lastStatus!]}`}` : ''}</small>
                  <span className={`doc-state ${STATE_CLASS[m.status]}`}><i />{STATUS_TEXT[m.status]}</span></span>
                <span className="go" aria-hidden="true">›</span>
              </Link>
                {/* 일반 문서는 목록에서 바로 맡긴다(사후조사는 요약표 입력이 기본이라 문서 화면에서 고를 때만) */}
                {m.kind === 'DOCUMENT' && src(m.id) && <button className="mini ai-btn doc-ai" onClick={() => ui.openModal(<RequestModal source={src(m.id)!} framework={lead} />)}>
                  <Icon name="sparkle" size={13} />{isOcrImage(src(m.id)?.mime) ? '글자 읽기' : '근거 찾기'}</button>}
              </li>))}</ul>}
        </section>
      )}
    </>
  );
}

/**
 * 문서 한 건의 전용 화면(/materials/:id): 문서 정보 · AI 분석 이력 · 삭제.
 * 일반 문서는 완전 삭제(파일 · 분석까지), 다른 종류는 기존처럼 값 확인 · 목록에서 숨기기
 */
export function MaterialPage() {
  const { id } = useParams();
  const materialId = Number(id);
  const ui = useUI();
  const nav = useNavigate();
  const { me } = useAuth();
  const consultant = me?.role === 'CONSULTANT';
  const { list } = useSites();
  const [sp, setSp] = useSearchParams();
  const revision = documentRevision(sp.get('revision'));
  const load = useLoad(() => api.get<MaterialDetail>(`/site-materials/${materialId}${revision ? `?revision=${revision}` : ''}`), [materialId, revision]);
  const d = load.data;
  const summary = d?.summary;
  const site = list.data?.find(s => s.id === summary?.siteId);
  if (!d || !summary) return <div className="page"><Loading cards={2} error={load.loading ? null : load.error} /></div>;
  const project = Number(sp.get('project'));
  const back = consultant ? (Number.isSafeInteger(project) && project > 0 ? `/projects/${project}` : '/projects')
    : `/materials?site=${summary.siteId}&kind=${summary.kind}`;
  const doc = summary.kind === 'DOCUMENT';
  const original = d.files.find(f => f.role === 'ORIGINAL');
  const past = d.revisions.some(r => r.id === d.revisionId && !r.current);
  const chooseRevision = (next: number | null) => setSp(p => {
    if (next == null) p.delete('revision'); else p.set('revision', String(next));
    return p;
  });
  const reupload = () => ui.openModal(<RegisterModal kind={summary.kind} material={d} materialId={materialId} onDone={() => load.reload()} />);
  const remove = () => ui.openModal(<DeleteModal id={materialId} name={materialName(summary)} onDone={() => nav(back)} />);
  return (
    <div className="page material-page">
      <PageHead crumb={`${summary.siteName} 문서`} title={materialName({ ...summary, reportYear: d.reportYear, surveyRound: d.surveyRound, referenceDate: d.referenceDate })}
        desc={doc ? [d.reportYear ? `${d.reportYear}년 발행` : null, original ? `${original.fileName} · ${fileSize(original.sizeBytes)}` : null,
          `${(d.revisions.find(r => r.id === d.revisionId)?.createdAt ?? summary.createdAt).slice(0, 10)} 올림`].filter(Boolean).join(' · ') : `${KIND_NAME[summary.kind]} · ${d.files.length}개 파일`}
        right={<Link className="ghost sm" to={back}>목록으로</Link>} />
      {doc && d.editable && <div className="doc-actions">
        <button className="mini" onClick={reupload}>파일 다시 올리기</button>
        <button className="mini danger" onClick={remove}>문서 삭제</button>
        <button className="mini" onClick={() => ui.openModal(<ConsultantShareModal materialId={materialId} />)}>컨설턴트 공유</button>
      </div>}
      {past && <div className="notebox" role="status"><span><b>{d.revisionNo}번째 판입니다.</b> 근거로 사용한 원본과 이력을 확인할 수 있습니다.</span>
        <button className="ghost sm" onClick={() => chooseRevision(null)}>지금 판으로</button></div>}
      <DocumentConnections links={d.evidenceLinks} />
      {/* 다음 할 일(AI 근거 찾기 · 분석 이력)을 첨부 파일 목록보다 먼저 둔다 */}
      <MaterialAiPanel key={`${materialId}:${d.revisionId}`} materialId={materialId} kind={summary.kind} siteId={summary.siteId} readOnly={past} fileIds={d.files.map(f => f.id)} />
      {doc && <section className="card"><div className="card-h"><h2>첨부 문서</h2></div>
        <FileList files={d.files} siteId={summary.siteId} siteName={summary.siteName} />
        {d.revisions.length > 1 && <details className="credit material-history"><summary>올린 이력 {d.revisions.length}건</summary>
          <ul className="ev-lines">{d.revisions.map(r => <li key={r.id}>{r.revisionNo}번째{r.current ? ' · 지금 판' : ''}
            {r.id !== d.revisionId && <> <button className="linkbtn" onClick={() => chooseRevision(r.current ? null : r.revisionNo)}>보기</button></>}</li>)}</ul>
        </details>}
      </section>}
      {!doc && <MaterialDetailLoader id={materialId} site={site} selectedRevision={revision} onRevisionChange={chooseRevision} onChanged={() => { load.reload(); }} />}
    </div>
  );
}

interface ConsultantShare {
  revisionId: number;
  projectId: number | null;
  projects: { id: number; regionName: string; startMonth: string; consultantName: string }[];
}

function ConsultantShareModal({ materialId }: { materialId: number }) {
  const ui = useUI();
  const api = useBoundApi();
  const path = `/site-materials/${materialId}/consultant-share`;
  const share = useLoad(() => api.get<ConsultantShare>(path), [materialId]);
  const [selected, setSelected] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const value = selected ?? String(share.data?.projectId ?? '');
  const save = async () => {
    if (!share.data) return;
    setBusy(true);
    try {
      await api.put(path, { revisionId: share.data.revisionId, projectId: value ? Number(value) : null });
      api.assertCurrent();
      ui.closeModal();
      ui.toast(value ? '담당 컨설턴트에게 문서를 공유했습니다.' : '문서 공유를 해제했습니다.');
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return <>
    <h3>컨설턴트 문서 공유</h3>
    <p className="s">선택한 프로젝트의 담당자가 이 판의 PDF를 열고 SSAFY GMS로 분석을 요청할 수 있습니다.</p>
    {share.loading || share.error ? <Loading error={share.error} /> : <div className="field">
      <label htmlFor="consultant-project">공유할 프로젝트</label>
      <select className="inp" id="consultant-project" value={value} disabled={busy} onChange={e => setSelected(e.target.value)}>
        <option value="">공유하지 않음</option>
        {share.data?.projectId != null && !share.data.projects.some(p => p.id === share.data?.projectId) &&
          <option value={share.data.projectId} disabled>담당 범위가 바뀐 프로젝트</option>}
        {share.data?.projects.map(p => <option key={p.id} value={p.id}>{p.regionName} · {p.startMonth} · {p.consultantName} (#{p.id})</option>)}
      </select>
      {share.data?.projects.length === 0 && <p className="note">이 사업장과 같은 읍면동의 담당 프로젝트가 없습니다.</p>}
    </div>}
    <div className="btns"><button className="ghost" onClick={ui.closeModal}>닫기</button>
      <button className="primary" disabled={busy || share.loading || !!share.error || selected === null} onClick={() => void save()}>저장</button></div>
  </>;
}

/** 일반 문서 완전 삭제 확인. 보고서 근거로 쓰는 문서면 서버가 막고 그 이유를 보여 준다 */
function DeleteModal({ id, name, onDone }: { id: number; name: string; onDone: () => void }) {
  const ui = useUI();
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const remove = async () => {
    setBusy(true); setProblem(null);
    try {
      await api.del(`/site-materials/${id}/permanent`);
      ui.closeModal(); ui.toast('문서를 삭제했습니다'); onDone();
    } catch (e) {
      setProblem(e instanceof ApiError ? e.message : '삭제하지 못했습니다. 다시 시도해 주세요.');
    } finally { setBusy(false); }
  };
  return (
    <>
      <h3>문서 삭제</h3>
      <p className="s"><b>{name}</b>과 이 문서의 AI 분석 기록(찾은 후보 포함)을 모두 지웁니다. 되돌릴 수 없습니다.</p>
      {problem && <p className="doc-problem" role="alert">{problem}</p>}
      <div className="btns"><button className="ghost" disabled={busy} onClick={ui.closeModal}>취소</button>
        <button className="primary danger" disabled={busy} onClick={() => void remove()}>{busy ? <Spinner /> : null}삭제</button></div>
    </>
  );
}

/** 자료 한 건 보기. revision 을 고르면 그 판을 읽기 전용으로 본다 */
export function MaterialDetailLoader({ id, site, onChanged, selectedRevision, onRevisionChange }: {
  id: number; site?: Site; onChanged?: () => void; selectedRevision?: number | null; onRevisionChange?: (r: number | null) => void;
}) {
  const [ownRevision, setOwnRevision] = useState<number | null>(null);
  const revision = selectedRevision === undefined ? ownRevision : selectedRevision;
  const setRevision = onRevisionChange ?? setOwnRevision;
  const load = useLoad(async () => ({ key: `${id}:${revision}`, detail: await api.get<MaterialDetail>(`/site-materials/${id}${revision ? `?revision=${revision}` : ''}`) }), [id, revision]);
  const detail = load.data?.key === `${id}:${revision}` ? load.data.detail : null;
  const changed = () => { load.reload(); onChanged?.(); };
  if (!detail) return <section className="card"><Loading cards={1} error={load.loading ? null : load.error} /></section>;
  return <MaterialDetailView id={id} d={detail} site={site} onChanged={changed} onSet={d => load.setData({ key: `${id}:${revision}`, detail: d })} revision={revision} onRevision={setRevision} />;
}

function MaterialDetailView({ id, d, site, onChanged, onSet, revision, onRevision }: {
  id: number; d: MaterialDetail; site?: Site; onChanged: () => void; onSet: (d: MaterialDetail) => void; revision: number | null; onRevision: (r: number | null) => void;
}) {
  const ui = useUI();
  const kind = d.summary?.kind;
  if (!kind) return <section className="card"><Empty icon="chat" title="자료를 불러오지 못했습니다" desc="" /></section>;
  const counts = { total: d.values.length, open: d.values.filter(v => v.reviewState === 'UNREVIEWED').length };
  const reviewed = counts.total - counts.open;
  const reupload = () => ui.openModal(<RegisterModal kind={kind} material={d} materialId={id} onDone={() => { onRevision(null); onChanged(); }} />);
  const archive = () => ui.openModal(<ArchiveModal id={id} onDone={onChanged} />);
  return (
    <section className="card material-detail">
      <div className="card-h">
        <h2>{KIND_NAME[kind]} <small>· {referenceText({ kind, reportYear: d.reportYear, surveyRound: d.surveyRound, referenceDate: d.referenceDate })}</small></h2>
        {d.editable && <div className="btns right">
          <button className="mini" onClick={reupload}>파일 다시 올리기</button>
          {kind === 'POST_EIA' && <button className="mini" onClick={() => ui.openModal(<ReferenceModal id={id} d={d} onDone={onChanged} />)}>기준 시점 · 범위 고치기</button>}
          <button className="mini ghost" onClick={archive}>목록에서 숨기기</button>
        </div>}
      </div>
      {revision != null && <div className="notebox" role="status"><span><b>{d.revisionNo}번째 판입니다.</b> 읽기만 할 수 있습니다.</span><button className="ghost sm" onClick={() => onRevision(null)}>지금 판으로</button></div>}
      <ol className="material-steps" aria-label="자료 상태">
        <li className="done"><b>원본 등록</b><small>{d.files.length}개 파일</small></li>
        {kind === 'POST_EIA'
          ? <li className={d.surveyRows.length ? 'done' : ''}><b>요약표 입력</b><small>{d.surveyRows.length}행</small></li>
          : <><li className={d.status === 'EXTRACTED' ? 'done' : d.status === 'EXTRACT_FAILED' ? 'fail' : ''}><b>추출 결과</b><small>{d.status === 'EXTRACTED' ? `${counts.total}개 · 사람이 확인하기 전` : STATUS_TEXT[d.status]}</small></li>
            <li className={counts.total > 0 && counts.open === 0 ? 'done' : ''}><b>사용자 확인</b><small>{reviewed} / {counts.total}개</small></li></>}
      </ol>
      {d.status === 'EXTRACT_FAILED' && <p className="doc-problem" role="alert">{d.extractMessage}</p>}
      {d.mappingVersion && <p className="note">회사 상세 정의서를 받기 전의 잠정 추출 기준입니다. 합성 자료로 확인한 기준이며, 값은 원본과 대조해 확인해 주세요.</p>}
      {d.extractNotes.length > 0 && <details className="credit"><summary>정의서로 정할 부분 {d.extractNotes.length}건</summary><ul className="ev-lines">{d.extractNotes.map((n, i) => <li key={i}>{n}</li>)}</ul></details>}

      <h3 className="doc-h">파일</h3>
      <FileList files={d.files} siteId={d.summary?.siteId} siteName={d.summary?.siteName} allowHistory={kind === 'POST_EIA'} />

      {kind === 'POST_EIA' && <SurveyTable id={id} d={d} onChanged={onChanged} />}
      {kind === 'IBAT' && <IbatPanel d={d} site={site} />}
      {kind === 'WWF_BRF' && <p className="note">참고용 위험 점수(1~5점)입니다. 진단 계산에 쓰지 않으며, ENCORE 압력 등급과 척도가 달라 합산 · 비교하지 않습니다.</p>}
      {kind !== 'POST_EIA' && <ValueTable id={id} d={d} onSet={onSet} />}

      {d.revisions.length > 1 && <details className="credit material-history"><summary>올린 이력 {d.revisions.length}건</summary>
        <ul className="ev-lines">{d.revisions.map(r => (
          <li key={r.id}>{r.revisionNo}번째 · {r.createdAt.slice(0, 16)} · {STATUS_TEXT[r.status]}{r.current ? ' · 지금 판' : ''}{r.extractMessage ? ` · ${r.extractMessage}` : ''}
            {!r.current && <> <button className="linkbtn" onClick={() => onRevision(r.revisionNo)}>보기</button></>}</li>))}</ul>
      </details>}
    </section>
  );
}

export function FileList({ files, siteId, siteName, allowHistory = true }: { files: MaterialFile[]; siteId?: number; siteName?: string; allowHistory?: boolean }) {
  const [sp] = useSearchParams();
  const sourceFile = documentRevision(sp.get('file'));
  const sourcePage = documentRevision(sp.get('page'));
  return (
    <ul className="material-files">{files.map(f => (
      <li key={f.id} id={`file-${f.id}`}><span><b>{f.fileName}</b><small className="muted">{ROLE_TEXT[f.role]} · {fileSize(f.sizeBytes)}</small></span>
        <a className="linkbtn" href={fileUrl(f.id, f.id === sourceFile && f.mime === 'application/pdf' ? sourcePage : null)} target="_blank" rel="noreferrer">{f.mime === 'application/pdf' || isOcrImage(f.mime) ? '열기' : '내려받기'}</a>
        {allowHistory && f.uploadId != null && <FileAnalysisHistory uploadId={f.uploadId} fileName={f.fileName} mime={f.mime} siteId={siteId} siteName={siteName} />}
      </li>))}</ul>
  );
}

/** 사후환경영향조사 조사결과 요약표: 항목 · 시기별 한 행. 사람이 입력하고 원본 쪽을 함께 남긴다 */
function SurveyTable({ id, d, onChanged }: { id: number; d: MaterialDetail; onChanged: () => void }) {
  const ui = useUI();
  const edit = (row?: SurveyRow) => ui.openModal(<SurveyRowModal id={id} files={d.files} row={row} onDone={onChanged} />);
  const remove = async (row: SurveyRow) => {
    try { await api.del(`/site-materials/${id}/survey-rows/${row.id}`); ui.toast('행을 지웠습니다'); onChanged(); } catch (e) { ui.fail(e); }
  };
  return (
    <>
      <h3 className="doc-h">조사 범위</h3>
      <p className="material-scope">{d.surveyScope}</p>
      <div className="doc-h material-table-h"><h3>조사결과 요약표</h3>{d.editable && <button className="mini" onClick={() => edit()}>행 추가</button>}</div>
      <p className="note">대기 · 수질 값은 주변 환경 농도입니다. 기업의 오염물질 배출량 근거로 쓰지 않습니다. 분기 · 지점별 측정표는 원본에서 확인합니다.</p>
      {d.surveyRows.length === 0 ? <Empty icon="file" title="입력한 행이 없습니다" desc="" /> : (
        <div className="material-scroll"><table className="tbl material-survey">
          <thead><tr><th>항목</th><th>기준연도 값<small> 평가서</small></th><th>현재 값<small> 사후조사</small></th><th>기준 · 만족</th><th>문제점 · 조치사항</th><th>조사 · 분석 방법</th><th>원본 위치</th>{d.editable && <th />}</tr></thead>
          <tbody>{d.surveyRows.map(r => (
            <tr key={r.id}>
              <td><b>{r.item}</b></td>
              <td className="num">{r.baselineValue ?? '-'}{r.baselineValue && r.unit ? ` ${r.unit}` : ''}{r.baselinePeriod && <small className="muted"><br />{r.baselinePeriod}</small>}</td>
              <td className="num">{r.currentValue ?? '-'}{r.currentValue && r.unit ? ` ${r.unit}` : ''}<small className="muted"><br />{r.period}</small></td>
              <td>{r.criterion && <small className="muted">{r.criterion}<br /></small>}{CRITERION_TEXT[r.criterionMet]}</td>
              <td className="wrap">{r.issueCause && <small className="muted">{r.issueCause}<br /></small>}{r.actionTaken ?? (r.issueCause ? '' : '-')}</td><td className="wrap">{r.method ?? '-'}</td>
              <td><a className="linkbtn" href={fileUrl(r.sourceFileId, r.sourcePage)} target="_blank" rel="noreferrer">{r.sourcePage}쪽</a><br /><small className="muted">{r.sourceFileName}</small></td>
              {d.editable && <td className="r"><button className="linkbtn" onClick={() => edit(r)}>고치기</button> <button className="linkbtn" onClick={() => void remove(r)}>지우기</button></td>}
            </tr>))}</tbody>
        </table></div>)}
    </>
  );
}

function SurveyRowModal({ id, files, row, onDone }: { id: number; files: MaterialFile[]; row?: SurveyRow; onDone: () => void }) {
  const ui = useUI();
  const [f, setF] = useState({
    item: row?.item ?? '', period: row?.period ?? '', baselinePeriod: row?.baselinePeriod ?? '', baselineValue: row?.baselineValue ?? '', currentValue: row?.currentValue ?? '', unit: row?.unit ?? '', criterion: row?.criterion ?? '',
    criterionMet: (row?.criterionMet ?? 'UNKNOWN') as CriterionMet, issueCause: row?.issueCause ?? '', actionTaken: row?.actionTaken ?? '', method: row?.method ?? '',
    sourceFileId: String(row?.sourceFileId ?? files[0]?.id ?? ''), sourcePage: String(row?.sourcePage ?? ''),
  });
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });
  const ok = f.item.trim() && f.period.trim() && (f.baselineValue.trim() || f.currentValue.trim()) && f.sourceFileId && /^[1-9]\d*$/.test(f.sourcePage);
  const save = async () => {
    setBusy(true);
    try {
      const body = { ...f, sourceFileId: Number(f.sourceFileId), sourcePage: Number(f.sourcePage) };
      if (row) await api.put(`/site-materials/${id}/survey-rows/${row.id}`, body); else await api.post(`/site-materials/${id}/survey-rows`, body);
      ui.closeModal(); ui.toast('저장했습니다'); onDone();
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return (
    <>
      <h3>{row ? '요약표 행 고치기' : '요약표 행 추가'}</h3>
      <p className="s">항목 · 시기마다 한 행입니다.</p>
      <div className="field"><label htmlFor="srItem">항목</label><input className="inp" id="srItem" list="srItems" maxLength={300} value={f.item} onChange={set('item')} />
        <datalist id="srItems">{SURVEY_ITEMS.map(x => <option key={x} value={x} />)}</datalist></div>
      <div className="row2">
        <div className="field"><label htmlFor="srBase">기준연도 값 <small>평가서 · GRI 101-7-a</small></label><input className="inp" id="srBase" maxLength={2000} value={f.baselineValue} onChange={set('baselineValue')} /></div>
        <div className="field"><label htmlFor="srBasePeriod">기준 시기 <small>선택</small></label><input className="inp" id="srBasePeriod" maxLength={100} value={f.baselinePeriod} onChange={set('baselinePeriod')} /></div>
      </div>
      <div className="row2">
        <div className="field"><label htmlFor="srNow">현재 값 <small>사후조사 결과</small></label><input className="inp" id="srNow" maxLength={2000} value={f.currentValue} onChange={set('currentValue')} /></div>
        <div className="field"><label htmlFor="srPeriod">조사 시기</label><input className="inp" id="srPeriod" maxLength={300} placeholder="예: 운영시 2단계 2025년 상반기" value={f.period} onChange={set('period')} /></div>
      </div>
      <div className="row2">
        <div className="field"><label htmlFor="srUnit">단위 <small>선택</small></label><input className="inp" id="srUnit" maxLength={100} value={f.unit} onChange={set('unit')} /></div>
        <div className="field"><label htmlFor="srCrit">기준 <small>선택</small></label><input className="inp" id="srCrit" maxLength={2000} value={f.criterion} onChange={set('criterion')} /></div>
      </div>
      <div className="field"><label htmlFor="srMet">기준 만족 여부 <small>GRI 101-7-b</small></label>
        <select className="sel" id="srMet" value={f.criterionMet} onChange={set('criterionMet')}>{(Object.keys(CRITERION_TEXT) as CriterionMet[]).map(k => <option key={k} value={k}>{CRITERION_TEXT[k]}</option>)}</select></div>
      <div className="field"><label htmlFor="srCause">문제점 발생요인 <small>선택</small></label><textarea className="inp" id="srCause" rows={2} maxLength={2000} value={f.issueCause} onChange={set('issueCause')} /></div>
      <div className="field"><label htmlFor="srAct">조치사항 · 저감대책 <small>선택</small></label><textarea className="inp" id="srAct" rows={2} maxLength={10000} value={f.actionTaken} onChange={set('actionTaken')} /></div>
      <div className="field"><label htmlFor="srMethod">조사 · 분석 방법 <small>선택</small></label><textarea className="inp" id="srMethod" rows={2} maxLength={3000} value={f.method} onChange={set('method')} /></div>
      <div className="row2">
        <div className="field"><label htmlFor="srFile">원본 파일</label>
          <select className="sel" id="srFile" value={f.sourceFileId} onChange={set('sourceFileId')}>{files.map(x => <option key={x.id} value={x.id}>{x.fileName}</option>)}</select></div>
        <div className="field"><label htmlFor="srPage">원본 쪽 <small>PDF 쪽 번호</small></label><input className="inp" id="srPage" inputMode="numeric" value={f.sourcePage} onChange={set('sourcePage')} /></div>
      </div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button><button className="primary" disabled={busy || !ok} onClick={() => void save()}>저장</button></div>
    </>
  );
}

/** 민감지역 5유형. IBAT 는 생물다양성 중요지역만 평가한다 */
const SENSITIVE_TYPES = ['생물다양성 중요지역', '생태계 건전성', '생태계 건전성 급감', '물 위험', '생태계서비스'];
const pick = (values: MaterialValue[], key: string) => values.find(v => v.key === key);
const shown = (v: MaterialValue | undefined) => (!v || v.reviewState === 'EXCLUDED' ? '-' : valueText(v));

/** IBAT 분석과 Terre 분석을 출처 · 시점 · 반경과 함께 나란히 둔다. 서로 다른 버퍼라 합치거나 환산하지 않는다 */
function IbatPanel({ d, site }: { d: MaterialDetail; site?: Site }) {
  const nearby = useLoad(() => (site ? api.get<SiteNearby>(`/sites/${site.id}/nearby`) : Promise.resolve(null)), [site?.id]);
  const n = nearby.data;
  const terreKm = n ? (n.coreRadiusM / 1000).toLocaleString() : null;
  const sensitive = n?.sensitiveAreas ?? [];
  const nearest = sensitive.length ? Math.min(...sensitive.map(a => a.distanceM)) : null;
  const inside = sensitive.some(a => a.inside);
  const species = n?.species.find(s => s.radiusM === n.coreRadiusM);
  const v = d.values;
  return (
    <>
      <h3 className="doc-h">IBAT 분석과 Terre 분석</h3>
      <p className="note">출처 표기: IBAT(유료 자료). 이 기업 계정 안에서만 볼 수 있습니다. IBAT 버퍼를 Terre 반경으로 바꾸어 해석하지 않습니다.</p>
      <div className="material-scroll"><table className="tbl material-compare">
        <thead><tr><th /><th>IBAT</th><th>Terre</th></tr></thead>
        <tbody>
          <tr><th scope="row">출처</th><td>IBAT 보고서</td><td>Terre 보호지역 자료</td></tr>
          <tr><th scope="row">기준 시점</th><td>분석일 {d.referenceDate ?? '-'}</td><td>{site?.lastAssessedAt ? `진단 ${site.lastAssessedAt.slice(0, 16)}` : '지금 자료 기준'}</td></tr>
          <tr><th scope="row">적용 범위</th><td>버퍼 {shown(pick(v, 'buffer'))}</td><td>{terreKm ? `분석 반경 ${terreKm} km` : '-'}</td></tr>
          <tr><th scope="row">민감지역 여부</th><td>{shown(pick(v, 'sensitive'))}</td><td>{n ? (inside ? '민감지역 안' : sensitive.length ? '반경 안 민감지역 있음' : '반경 안에 없음') : '-'}</td></tr>
          <tr><th scope="row">보호지역 최소 거리</th><td>{shown(pick(v, 'pa_min_distance'))}</td><td>{nearest != null ? `${Math.round(nearest).toLocaleString()} m` : '-'}</td></tr>
          <tr><th scope="row">KBA 최소 거리</th><td>{shown(pick(v, 'kba_min_distance'))}</td><td>Terre 자료에 없음</td></tr>
          <tr><th scope="row">보호지역 개수</th><td>{shown(pick(v, 'pa_count'))}</td><td>{n ? `${sensitive.length}개` : '-'}</td></tr>
          <tr><th scope="row">KBA 개수</th><td>{shown(pick(v, 'kba_count'))}</td><td>Terre 자료에 없음</td></tr>
          <tr><th scope="row">멸종위기종</th><td>{ibatSpeciesText(v)} <small className="muted">출현 가능 종</small></td><td>{species ? `${species.total}종` : '-'} <small className="muted">관측 기록</small></td></tr>
        </tbody>
      </table></div>
      <p className="note">IBAT 의 출현 가능 종은 실제 관측이나 현재 서식 확인이 아니며, 관측 기록으로 등록하지 않습니다.</p>
      <h3 className="doc-h">민감지역 유형</h3>
      <ul className="material-types">{SENSITIVE_TYPES.map((t, i) => <li key={t}><span>{t}</span><b>{i === 0 ? shown(pick(v, 'sensitive')) : VALUE_STATE_TEXT.NOT_ASSESSED}</b></li>)}</ul>
      {site && <p className="note">사업장 면적(GRI 101-5-a): {site.areaHa != null ? `${site.areaHa.toLocaleString()} ha` : '입력 전입니다. 점 좌표 사업장은 면적을 계산하지 않으니 지도에서 사업장을 고쳐 입력해 주세요.'}</p>}
    </>
  );
}

const SECTION_NAME: Record<string, string> = {
  IBAT_SUMMARY: '요약 값', IBAT_PROTECTED_AREA: '보호지역 목록 · 사업장까지 거리', IBAT_KBA: 'KBA 목록 · 사업장까지 거리',
  BRF_META: '파일 정보', BRF_RISK_TYPE: '위험 유형 3개(1~5점)', BRF_CATEGORY: '위험 범주 15개(1~5점)',
};

/** 추출한 값을 원본 위치와 함께 보여 주고 사람이 확인 · 수정 · 제외한다 */
function ValueTable({ id, d, onSet }: { id: number; d: MaterialDetail; onSet: (d: MaterialDetail) => void }) {
  const ui = useUI();
  if (d.values.length === 0) return null;
  const sections = [...new Set(d.values.map(v => v.section))];
  const confirmSection = async (section: string) => {
    try { onSet(await api.post<MaterialDetail>(`/site-materials/${id}/values/confirm-section`, { section })); } catch (e) { ui.fail(e); }
  };
  const review = async (v: MaterialValue, action: string) => {
    try { onSet(await api.patch<MaterialDetail>(`/site-materials/${id}/values/${v.id}`, { action })); } catch (e) { ui.fail(e); }
  };
  return (
    <>
      <h3 className="doc-h">추출 결과</h3>
      {sections.map(section => (
        <div key={section} className="material-section">
          <div className="material-table-h"><h4>{SECTION_NAME[section] ?? section}</h4>
            {d.editable && d.values.some(v => v.section === section && v.reviewState === 'UNREVIEWED') && <button className="linkbtn" onClick={() => void confirmSection(section)}>이 묶음 모두 확인</button>}</div>
          <div className="material-scroll"><table className="tbl material-values">
            <thead><tr><th>항목</th><th>값</th><th>원본 위치</th><th>상태</th>{d.editable && <th />}</tr></thead>
            <tbody>{d.values.filter(v => v.section === section).map(v => (
              <tr key={v.id} className={v.reviewState === 'EXCLUDED' ? 'excluded' : ''}>
                <td>{v.label}</td>
                <td className={v.state === 'VALUE' ? 'num' : 'muted'}>{valueText(v)}{v.reviewState === 'CORRECTED' && <small className="muted"><br />원본: {v.extractedState === 'VALUE' ? v.extractedText : VALUE_STATE_TEXT[v.extractedState]}</small>}</td>
                <td>{v.sourceSheet && <button className="linkbtn" onClick={() => ui.openModal(<SourceModal value={v} />)}>{v.sourceSheet} · {v.sourceCell}</button>}</td>
                <td><span className={`doc-state st-${v.reviewState === 'UNREVIEWED' ? 'open' : v.reviewState === 'EXCLUDED' ? 'excluded' : 'approved'}`}><i />{REVIEW_TEXT[v.reviewState]}</span></td>
                {d.editable && <td className="r material-actions">
                  {v.reviewState === 'UNREVIEWED'
                    ? <><button className="linkbtn" onClick={() => void review(v, 'CONFIRM')}>확인</button> <button className="linkbtn" onClick={() => ui.openModal(<CorrectModal id={id} value={v} onSet={onSet} />)}>고침</button> <button className="linkbtn" onClick={() => void review(v, 'EXCLUDE')}>제외</button></>
                    : <button className="linkbtn" onClick={() => void review(v, 'RESET')}>되돌리기</button>}
                </td>}
              </tr>))}</tbody>
          </table></div>
        </div>))}
    </>
  );
}

function SourceModal({ value }: { value: MaterialValue }) {
  const ui = useUI();
  const load = useLoad(() => api.get<ValueSource>(`/site-materials/values/${value.id}/source`), [value.id]);
  const s = load.data;
  return (
    <>
      <h3>원본 위치</h3>
      <p className="s">{value.label}</p>
      {!s ? (load.error ? <p className="doc-problem" role="alert">{load.error}</p> : <p className="muted"><Spinner /> 원본을 읽고 있습니다…</p>) : <div className="kvs plain">
        <div className="kv"><span>파일</span><b>{s.fileName}</b></div>
        <div className="kv"><span>시트 · 칸</span><b>{s.sheet} · {s.cell}</b></div>
        <div className="kv"><span>원본의 값</span><b>{s.storedText || '(빈칸)'}</b></div>
        <div className="kv"><span>추출한 값</span><b>{s.extractedText || '(빈칸)'}</b></div>
        <div className="kv"><span>대조</span><b>{s.matches ? '같음' : '다름'}</b></div>
      </div>}
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>닫기</button></div>
    </>
  );
}

function CorrectModal({ id, value, onSet }: { id: number; value: MaterialValue; onSet: (d: MaterialDetail) => void }) {
  const ui = useUI();
  const [state, setState] = useState<ValueState>(value.state);
  const [text, setText] = useState(value.text ?? '');
  const [busy, setBusy] = useState(false);
  const save = async () => {
    setBusy(true);
    try { onSet(await api.patch<MaterialDetail>(`/site-materials/${id}/values/${value.id}`, { action: 'CORRECT', state, text })); ui.closeModal(); } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return (
    <>
      <h3>값 고치기</h3>
      <p className="s">{value.label}. 원본에서 읽은 값은 그대로 남습니다.</p>
      <div className="field"><label htmlFor="mvState">상태</label>
        <select className="sel" id="mvState" value={state} onChange={e => setState(e.target.value as ValueState)}>{(Object.keys(VALUE_STATE_TEXT) as ValueState[]).map(k => <option key={k} value={k}>{VALUE_STATE_TEXT[k]}</option>)}</select></div>
      {state === 'VALUE' && <div className="field"><label htmlFor="mvText">값</label><input className="inp" id="mvText" value={text} onChange={e => setText(e.target.value)} /></div>}
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button><button className="primary" disabled={busy || (state === 'VALUE' && !text.trim())} onClick={() => void save()}>저장</button></div>
    </>
  );
}

function ReferenceModal({ id, d, onDone }: { id: number; d: MaterialDetail; onDone: () => void }) {
  const ui = useUI();
  const [year, setYear] = useState(String(d.reportYear ?? ''));
  const [round, setRound] = useState(String(d.surveyRound ?? ''));
  const [scope, setScope] = useState(d.surveyScope ?? '');
  const [busy, setBusy] = useState(false);
  const save = async () => {
    setBusy(true);
    try { await api.put(`/site-materials/${id}/reference`, { reportYear: Number(year), surveyRound: Number(round), surveyScope: scope }); ui.closeModal(); ui.toast('저장했습니다'); onDone(); } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return (
    <>
      <h3>기준 시점 · 범위 고치기</h3>
      <div className="row2">
        <div className="field"><label htmlFor="mrYear">보고 연도</label><input className="inp" id="mrYear" inputMode="numeric" value={year} onChange={e => setYear(e.target.value)} /></div>
        <div className="field"><label htmlFor="mrRound">차년도</label><input className="inp" id="mrRound" inputMode="numeric" value={round} onChange={e => setRound(e.target.value)} /></div>
      </div>
      <div className="field"><label htmlFor="mrScope">실제 조사 범위</label><textarea className="inp" id="mrScope" rows={3} maxLength={3000} value={scope} onChange={e => setScope(e.target.value)} /></div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button><button className="primary" disabled={busy || !/^\d{4}$/.test(year) || !/^\d+$/.test(round) || !scope.trim()} onClick={() => void save()}>저장</button></div>
    </>
  );
}

function ArchiveModal({ id, onDone }: { id: number; onDone: () => void }) {
  const ui = useUI();
  const archive = async () => {
    try { await api.del(`/site-materials/${id}`); ui.closeModal(); ui.toast('목록에서 숨겼습니다'); onDone(); } catch (e) { ui.fail(e); }
  };
  return (
    <>
      <h3>목록에서 숨기기</h3>
      <p className="s">파일과 값은 지우지 않고 목록에서만 뺍니다. 숨긴 자료가 있는 사업장은 삭제할 수 없습니다.</p>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button><button className="primary danger" onClick={() => void archive()}>숨기기</button></div>
    </>
  );
}

interface PickedFile { file: File; role: FileRole; upload: UploadState }

/** 문서 올리기와 다시 올리기. 파일을 먼저 나눠 올린 뒤 자료를 저장하므로, 중간에 실패해도 지금 자료는 그대로다 */
function RegisterModal({ kind, site, material, materialId, onDone }: { kind: MaterialKind; site?: Site; material?: MaterialDetail; materialId?: number; onDone: (r: RegisterResult) => void }) {
  const ui = useUI();
  const api = useBoundApi();
  // 분할·다중 파일의 다음 단계도 양식을 연 계정에 묶는다. 전역 업로드 기본값은 사용하지 않는다.
  const uploadDeps: NonNullable<Parameters<typeof uploadFile>[3]> = {
    start: (fileName, sizeBytes) => api.post('/site-materials/uploads', { fileName, sizeBytes }),
    status: token => { api.assertCurrent(); return api.get(`/site-materials/uploads/${token}`); },
    chunk: (token, index, bytes) => api.putBytes(`/site-materials/uploads/${token}/chunks/${index}`, bytes),
    complete: token => api.post(`/site-materials/uploads/${token}/complete`),
    cancel: token => api.del(`/site-materials/uploads/${token}`),
  };
  const survey = kind === 'POST_EIA';
  const doc = kind === 'DOCUMENT';
  const [year, setYear] = useState(String(material?.reportYear ?? ''));
  const [round, setRound] = useState(String(material?.surveyRound ?? ''));
  const [scope, setScope] = useState(material?.surveyScope ?? '');
  const [date, setDate] = useState(material?.referenceDate ?? '');
  const [title, setTitle] = useState('');
  const [picked, setPickedState] = useState<PickedFile[]>([]);
  const [keep, setKeep] = useState<Set<number>>(new Set(material?.files.map(f => f.id) ?? []));
  const [progress, setProgress] = useState<UploadProgress | null>(null);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const setPicked = (next: SetStateAction<PickedFile[]>) => { setProblem(null); setPickedState(next); };
  const add = (role: FileRole, files: File[]) => {
    if (!files.length) return;
    const incoming = files.map(file => ({ file, role, upload: {} as UploadState }));
    if (role === 'SOURCE_XLSX') setKeep(prev => new Set([...prev].filter(id => material?.files.find(f => f.id === id)?.role !== 'SOURCE_XLSX')));
    setPicked(prev => (role === 'SOURCE_XLSX' ? [...prev.filter(p => p.role !== 'SOURCE_XLSX'), incoming[0]] : [...prev, ...incoming]));
  };
  const referenceOk = survey ? /^\d{4}$/.test(year) && /^\d+$/.test(round) && scope.trim() : doc ? !year.trim() || /^\d{4}$/.test(year.trim()) : /^\d{4}-\d{2}-\d{2}$/.test(date);
  const hasFile = picked.length + keep.size > 0;
  const missing = missingParts([...(material?.files.filter(f => keep.has(f.id)).map(f => f.fileName) ?? []), ...picked.map(p => p.file.name)]);
  const pickerFor = (role: FileRole, control: React.ReactNode) => {
    const mine = picked.filter(p => p.role === role);
    return (
      <div className="material-pick">
        {control}
        {mine.length > 0 && <ul className="material-keep">{mine.map(p => (
          <li key={`${p.file.name}:${p.file.size}`}><span>{p.file.name} <small className="muted">{fileSize(p.file.size)}{p.upload.done ? ' · 올림' : ''}</small></span>
            <button className="linkbtn" disabled={busy} onClick={() => setPicked(prev => prev.filter(x => x !== p))}>빼기</button></li>))}</ul>}
      </div>
    );
  };
  const submit = async () => {
    setBusy(true); setProblem(null);
    try {
      const refs = [];
      for (const p of picked) refs.push({ token: await uploadFile(p.file, p.upload, setProgress, uploadDeps), role: p.role });
      setProgress(null);
      const body = { kind, reportYear: survey || (doc && year.trim()) ? Number(year) : undefined, surveyRound: survey ? Number(round) : undefined, surveyScope: survey ? scope : undefined, referenceDate: survey ? undefined : date, files: refs, keepFileIds: [...keep],
        title: doc && !material ? title.trim() || undefined : undefined };
      const result = material && materialId != null
        ? await api.post<RegisterResult>(`/site-materials/${materialId}/revisions`, body)
        : await api.post<RegisterResult>(`/sites/${site!.id}/materials`, body);
      api.assertCurrent();
      ui.closeModal();
      ui.toast(result.applied ? result.message ?? '저장했습니다' : result.message ?? '기존 값을 그대로 두었습니다');
      result.warnings.forEach(w => ui.toast(w));
      onDone(result);
    } catch (e) {
      // 제목이 겹치는 것은 올리기 실패가 아니다: 받은 파일은 그대로 두고 제목만 고쳐 다시 누르면 된다
      if (e instanceof ApiError && e.code === 'MATERIAL_TITLE_TAKEN') setProblem(e.message);
      else setProblem(`${(e as { message?: string }).message ?? '올리지 못했습니다.'} 다시 누르면 받은 부분부터 이어서 올립니다.`);
    } finally { setBusy(false); setProgress(null); }
  };
  return (
    <>
      <h3>{material ? `${KIND_NAME[kind]} 파일 다시 올리기` : `${KIND_NAME[kind]} 올리기`}</h3>
      {site && <p className="s">{site.name}에 올립니다.</p>}
      {material && <p className="s">새 판으로 저장합니다. {survey ? '입력한 요약표는 새 판으로 옮깁니다.' : '새 Excel 을 읽지 못하면 지금 값을 그대로 둡니다. Excel 을 그대로 두면 값과 확인 상태도 그대로입니다.'}</p>}
      {survey ? <>
        <div className="row2">
          <div className="field"><label htmlFor="mYear">보고 연도</label><input className="inp" id="mYear" inputMode="numeric" placeholder="예: 2025" value={year} onChange={e => setYear(e.target.value)} /></div>
          <div className="field"><label htmlFor="mRound">차년도</label><input className="inp" id="mRound" inputMode="numeric" placeholder="예: 3" value={round} onChange={e => setRound(e.target.value)} /></div>
        </div>
        <div className="field"><label htmlFor="mScope">실제 조사 범위 <small>보고서가 다루는 사업지구 등</small></label><textarea className="inp" id="mScope" rows={2} maxLength={3000} value={scope} onChange={e => setScope(e.target.value)} /></div>
      </> : doc ? <>
        {!material && <div className="field"><label htmlFor="mTitle">제목 <small>비우면 파일 이름으로</small></label>
          <input className="inp" id="mTitle" maxLength={300} placeholder="예: 2025 지속가능경영보고서" value={title} onChange={e => setTitle(e.target.value)} /></div>}
        <div className="field"><label htmlFor="mYear">발행 연도 <small>선택</small></label><input className="inp" id="mYear" inputMode="numeric" placeholder="예: 2025" value={year} onChange={e => setYear(e.target.value)} /></div>
      </>
        : <div className="field"><label htmlFor="mDate">{kind === 'IBAT' ? '분석일' : '내보낸 날짜'}</label><input className="inp" id="mDate" type="date" value={date} onChange={e => setDate(e.target.value)} /></div>}

      {material && material.files.length > 0 && <div className="field"><label>지금 파일에서 남길 것</label>
        <ul className="material-keep">{material.files.map(f => <li key={f.id}><label className="doc-confirm"><input type="checkbox" checked={keep.has(f.id)} onChange={e => setKeep(prev => { const n = new Set(prev); if (e.target.checked) n.add(f.id); else n.delete(f.id); return n; })} /><span>{f.fileName} <small className="muted">{ROLE_TEXT[f.role]}</small></span></label></li>)}</ul></div>}

      {doc ? pickerFor('ORIGINAL', <FilePick id="mOriginal" label="PDF 또는 이미지" hint="PDF 500MiB · 500쪽 / 이미지 30MiB · 2,500만 픽셀" types="PDF · JPG · JPEG · PNG 중 1개" accept=".pdf,.jpg,.jpeg,.png" disabled={busy} onPick={f => add('ORIGINAL', f.slice(0, 1))} />)
        : survey
        ? pickerFor('ORIGINAL', <FilePick id="mOriginal" label="원본 파일" hint="나눠진 파일은 함께 고르세요" types="PDF · DOCX · XLSX" accept=".pdf,.docx,.doc,.xlsx" multiple disabled={busy} onPick={f => add('ORIGINAL', f)} />)
        : <>
          {pickerFor('SOURCE_XLSX', <FilePick id="mXlsx" label="원본 Excel" hint={kind === 'IBAT' ? 'report_data.xlsx' : 'rfs_export.xlsx'} types="XLSX 1개" accept=".xlsx" disabled={busy} onPick={f => add('SOURCE_XLSX', f)} />)}
          {pickerFor('VIEW_PDF', <FilePick id="mPdf" label="열람용 PDF" hint="선택" types="PDF" accept=".pdf" multiple disabled={busy} onPick={f => add('VIEW_PDF', f)} />)}
        </>}
      {survey && missing.length > 0 && <p className="doc-block-note" role="note">나눠진 파일에서 빠진 번호가 있습니다: {missing.join(', ')}</p>}
      {progress && <p className="muted" role="status"><Spinner /> {progress.fileName} {Math.round(progress.sent / progress.total * 100)}%</p>}
      {problem && <p className="doc-problem" role="alert">{problem}</p>}
      <div className="btns"><button className="ghost" disabled={busy} onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={busy || !referenceOk || !hasFile} onClick={() => void submit()}>{busy ? <Spinner /> : null}{material ? '다시 올리기' : '올리기'}</button></div>
    </>
  );
}

/** 파일 고르기. 고르기 창과 끌어 놓기를 함께 받는다. 끌어 놓은 파일은 고르기 창의 형식 제한을 거치지 않으니 여기서 거른다 */
function FilePick({ id, label, hint, types, accept, multiple, disabled, onPick }: {
  id: string; label: string; hint?: string; types: string; accept: string; multiple?: boolean; disabled?: boolean; onPick: (files: File[]) => void;
}) {
  const ui = useUI();
  const [over, setOver] = useState(false);
  const drop = (e: DragEvent) => {
    e.preventDefault();
    setOver(false);
    if (disabled) return;
    const dropped = [...e.dataTransfer.files];
    const allowed = accept.split(',');
    const usable = dropped.filter(f => allowed.some(ext => f.name.toLowerCase().endsWith(ext)));
    if (usable.length < dropped.length) ui.toast(`${types} 파일만 올릴 수 있습니다`);
    onPick(multiple ? usable : usable.slice(0, 1));
  };
  return (
    <div className="field"><label htmlFor={id}>{label} {hint && <small>{hint}</small>}</label>
      <label htmlFor={id} className={`file-drop ${over ? 'over' : ''} ${disabled ? 'disabled' : ''}`}
        onDragOver={e => { e.preventDefault(); setOver(true); }} onDragLeave={() => setOver(false)} onDrop={drop}>
        <input id={id} type="file" accept={accept} multiple={multiple} disabled={disabled} onChange={e => { onPick([...(e.target.files ?? [])]); e.target.value = ''; }} />
        <Icon name="upload" size={18} />
        <span><b>파일 선택</b> 또는 끌어 놓기</span>
        <small>{types}</small>
      </label></div>
  );
}
