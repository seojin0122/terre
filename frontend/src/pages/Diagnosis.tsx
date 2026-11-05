// 진단(02 단계). 지도 오른쪽 패널 안에 열린다. 위에서부터
//   예전 진단 안내(한 화면에 한 번만) → 사업 활동 정보 입력 · 저장하고 진단(기능명세 12행) → 잠재 압력 13개(13행, #57)
//   → 확인 우선 그룹 · 이슈 · 신뢰도(15행, #83)
// 진단할 사업장은 지도에서 고른 사업장(주소의 ?site=)이다.

import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { LoadError } from '../components/LoadError';
import { HexCard } from '../components/HexCard';
import { DIAGNOSIS_TEXT as T } from '../copy/diagnosis';
import { diagnosisApi } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { canUseActions } from '../lib/actionPanel';
import { clearJourney, journeyUrl } from '../lib/journey';
import { useMapView } from '../analysis/scene';
import { DiagnosisActivity } from './DiagnosisActivity';
import { DiagnosisPressures } from './DiagnosisPressures';
import { DiagnosisIssues } from './DiagnosisIssues';
import { DiagnosisCoverage } from './DiagnosisCoverage';
import { DiagnosisLocation, DiagnosisSummary, type DiagnosisAssessment } from './DiagnosisReference';
import { usePageTitle } from './usePageTitle';
import '../styles/diagnosis.css';
import '../styles/diagnosisReference.css';

export function Diagnosis() {
  usePageTitle(T.title);
  const { me } = useAuth();
  const st = useMapView().sites;

  let body;
  if (me?.role !== 'CORP') body = <div className="empty-note">{T.consultantLater}</div>;
  else if (st.site) body = <DiagnosisFor key={st.site.id} />;
  else if (st.sites === null) {
    body = st.listError
      ? <LoadError message={`${T.loadError} ${st.listError}`} retryLabel={T.retry} onRetry={st.reload} />
      : <div className="empty-note">{T.sitesLoading}</div>;
  } else if (!st.sites.length) {
    body = (
      <div className="empty-note">
        {T.noSites} <Link className="linkbtn" to="/map">{T.toMap}</Link>
      </div>
    );
  } else {
    body = (
      <div className="dg-pick">
        <p>{T.pickSite}</p>
        {st.sites.map(s => (
          <button type="button" key={s.id} className="mini" onClick={() => st.chooseSite(s.id)}>{s.name}</button>
        ))}
      </div>
    );
  }

  return (
    <section className="page diagnosis diagnosis-page">
      <div className="page-h"><h1>{T.title}</h1></div>
      {body}
    </section>
  );
}

/** 고른 사업장 하나의 진단. 저장하고 진단하면 최근 진단을 다시 받는다 */
function DiagnosisFor() {
  const st = useMapView().sites;
  const site = st.site!;
  const [, setSp] = useSearchParams();
  // 이 값을 올리면 최근 진단을 다시 받는다
  const [version, setVersion] = useState(0);
  const latest = useLoad(`assessment:${site.id}:${version}`, () => diagnosisApi.latest(site.id), T.loadError);
  const a = latest.data as DiagnosisAssessment | undefined;
  const canContinue = canUseActions(a, site.id, site.orgId);
  const detail = st.detail.data;
  // 저장은 됐는데 진단이 실패한 이유. 저장 뒤 상세를 다시 받으며 입력 카드가 새로 그려져도 남게 여기에 둔다
  const [runError, setRunError] = useState<string | null>(null);

  const done = (error: string | null) => {
    setSp(prev => clearJourney(new URLSearchParams(prev)), { replace: true });
    setRunError(error);
    setVersion(v => v + 1);
    st.reload(); // 목록 · 지도 · 사업장 카드도 바뀐 업종으로
  };

  return (
    <>
      <nav className="section-nav" aria-label="진단 내용 바로가기">
        {(a ? [['diagnosis-summary', '요약'], ['diagnosis-map', '3D 지도'], ['diagnosis-issues', '이슈'], ['diagnosis-basis', '진단 근거'], ['diagnosis-coverage', '공시 준비']]
          : [['diagnosis-map', '3D 지도'], ['diagnosis-coverage', '공시 준비']]).map(([id, label]) => <button type="button" key={id} onClick={() => document.getElementById(id)?.scrollIntoView({ block: 'start' })}>{label}</button>)}
      </nav>
      {/* #57 완료 조건: 예전 진단 안내는 한 화면에 한 번만 */}
      {a && !canContinue && (
        <div className="notebox warn" role="status">
          <b>{a.stale === false ? '활동 추천을 보려면 다시 진단해 주세요.' : T.staleTitle}</b> {a.staleReason ?? (a.stale === false ? '이 진단에는 활동 추천 기록이 없습니다.' : T.staleDefault)} {T.staleAction}
        </div>
      )}
      {!detail ? (
        st.detail.error
          ? <LoadError message={`${T.loadError} ${st.detail.error}`} retryLabel={T.retry} onRetry={st.detail.retry} />
          : <div className="empty-note">{T.siteLoading}</div>
      ) : (
        // 저장한 값이 바뀌면 입력칸도 새 값으로 다시 그린다
        <DiagnosisActivity
          key={[detail.industryCode, detail.energySource, detail.processText, detail.scaleText, detail.materialText, JSON.stringify(detail.industryMapping ?? null)].join('|')}
          site={detail} hasResult={!!a} open={!a || !canContinue} onStart={() => setRunError(null)} onDone={done} />
      )}
      {runError && <p className="form-error" role="alert">{runError}</p>}
      {latest.loading ? (
        <div className="empty-note">{T.assessLoading}</div>
      ) : latest.error ? (
        <LoadError message={latest.error} retryLabel={T.retry} onRetry={latest.retry} />
      ) : a ? (
        <>
          <DiagnosisSummary a={a} />
          <div id="diagnosis-map"><HexCard siteId={site.id} assessment={a} scopeKey={`${version}:${detail?.lat}:${detail?.lng}:${a.id}:${a.stale}`} /></div>
          <DiagnosisIssues title="확인할 이슈" issues={a.issues} detailLocked={a.issueLimit != null}
            renderAction={canContinue ? issue => <Link className="linkbtn" to={journeyUrl('/action', {
              siteId: site.id, orgId: site.orgId, assessmentId: a.id, issueCode: issue.code!,
            })}>{issue.name} · 대응 활동과 준비 자료 보기 →</Link> : undefined} />
          <details className="card fold-card" id="diagnosis-basis">
            <summary><strong>{a.stale === false ? '진단 근거 자세히 보기' : '저장된 진단 근거 자세히 보기'}</strong><span>업종의 잠재 압력 · 위치 민감도</span></summary>
            <div className="grid2 fold-body"><DiagnosisPressures a={a} inBasis /><DiagnosisLocation a={a} /></div>
          </details>
        </>
      ) : (
        <div className="empty-note">{T.notYet}</div>
      )}
      {!a && <div id="diagnosis-map"><HexCard siteId={site.id} scopeKey={`${version}:${detail?.lat}:${detail?.lng}`} /></div>}
      <DiagnosisCoverage site={site} revision={version} assessmentLoading={latest.loading} assessmentError={latest.error}
        stale={!!a && a.stale !== false} />
    </>
  );
}
