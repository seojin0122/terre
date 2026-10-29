// 고객 프로젝트 상세(#67, 화면명세서 S-22 · 기능명세 F-26). 컨설턴트 · 관리자만 연다(기업 담당자는 접근 거절).
//   ① 기록 수: 전체 · 좌표 있음 · 보호등급 있음
//   ② 관측 지점 지도: 좌표 있는 기록만, 보호등급 있는 것 먼저. 정확한 좌표는 이 화면에서만 보인다
//   ③ 최근 기록 표(최근 올린 것부터 200줄). 좌표 없는 행도 여기에는 남는다
// 기록을 올리면 상세(기록 수 · 최근 기록)와 관측 지점을 다시 받는다. 목록은 이 화면에 다시 들어갈 때 새로 받는다.

import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router';
import { ApiError, projectApi, type ProjectDetail } from '../lib/api';
import { attachObsMap, detachObsMap, showObsPoints } from '../lib/map';
import { useLoad } from '../lib/useLoad';
import { LoadError } from '../components/LoadError';
import { PROJECTS_TEXT as T } from '../copy/projects';
import { ObservationUploadModal } from './ProjectObservationUpload';
import { ProjectsDenied } from './Projects';
import { usePageTitle } from './usePageTitle';
import '../styles/projects.css';

/** 상세 응답. 403 은 접근 거절 화면, 404 는 없는 프로젝트 화면을 보인다(오류 · 다시 시도가 아니라) */
type DetailResult = { detail: ProjectDetail } | { denied: true } | { missing: true };

async function loadDetail(id: number): Promise<DetailResult> {
  if (!Number.isSafeInteger(id) || id <= 0) return { missing: true };
  try {
    return { detail: await projectApi.detail(id) };
  } catch (e) {
    if (e instanceof ApiError && e.status === 403) return { denied: true };
    if (e instanceof ApiError && e.status === 404) return { missing: true };
    throw e;
  }
}

export function ProjectDetailPage() {
  const id = Number(useParams().id);
  const d = useLoad(`project-${id}`, () => loadDetail(id), T.detailError);
  const [uploading, setUploading] = useState(false);
  // 올릴 때마다 늘려 관측 지점도 다시 받는다(좌표 없는 행만 올려 기록 수만 바뀌어도 함께)
  const [uploads, setUploads] = useState(0);
  // 올린 뒤 다시 받는 동안 · 다시 받기에 실패해도 지난 값을 보인다(올리기 창 · 결과 · 지도가 사라지지 않게)
  const fresh = d.data && 'detail' in d.data ? d.data.detail : null;
  const [kept, setKept] = useState<ProjectDetail | null>(null);
  if (fresh && fresh !== kept) setKept(fresh);
  const detail = fresh ?? (kept?.project.id === id ? kept : null);
  usePageTitle(detail ? `${detail.project.orgName} · ${detail.project.regionName}` : T.title);

  if (d.data && 'denied' in d.data) return <ProjectsDenied />;
  if (d.data && 'missing' in d.data) {
    return (
      <section className="page">
        <h1 className="page-title">{T.notFoundTitle}</h1>
        <p className="page-desc">{T.notFoundDesc}</p>
        <Link to="/projects" className="btn">{T.backToList}</Link>
      </section>
    );
  }

  return (
    <section className="page projects">
      <div className="projects-head">
        <div>
          <h1 className="page-title">{detail ? `${detail.project.orgName} · ${detail.project.regionName}` : T.title}</h1>
          {detail && <p className="page-desc">{T.detailDesc(detail.project.startMonth, detail.project.lastRecordMonth)}</p>}
        </div>
        <div className="projects-acts">
          <Link to="/projects" className="btn">{T.backToList}</Link>
          <button type="button" className="btn primary" disabled={!detail} onClick={() => setUploading(true)}>{T.upload}</button>
        </div>
      </div>

      {!detail ? (
        <div className="projects-card">
          {d.error ? <LoadError message={d.error} retryLabel={T.retry} onRetry={d.retry} /> : <p className="projects-empty">{T.detailLoading}</p>}
        </div>
      ) : (
        <>
          {d.error && <LoadError message={d.error} retryLabel={T.retry} onRetry={d.retry} />}
          <div className="projects-stats">
            <Stat label={T.statRecords} value={detail.records} />
            <Stat label={T.statGeo} value={detail.withCoordinates} note={T.statGeoNote} />
            <Stat label={T.statGraded} value={detail.graded} note={T.statGradedNote} />
          </div>
          <ObservationMap projectId={detail.project.id} version={uploads} />
          <RecentTable detail={detail} />
        </>
      )}

      {uploading && detail && (
        <ObservationUploadModal project={detail.project} onClose={() => setUploading(false)}
          onUploaded={() => {
            setUploads(n => n + 1);
            d.retry();
          }} />
      )}
    </section>
  );
}

function Stat({ label, value, note }: { label: string; value: number; note?: string }) {
  return (
    <div className="projects-card projects-stat">
      <p className="projects-stat-h">{label}</p>
      <p className="projects-stat-v num">{T.rows(value)}</p>
      {note && <p className="hint">{note}</p>}
    </div>
  );
}

/** 관측 지점 지도. version 이 바뀌면(새로 올림) 점을 다시 받는다 */
function ObservationMap({ projectId, version }: { projectId: number; version: number }) {
  const host = useRef<HTMLDivElement>(null);
  const pts = useLoad(`points-${projectId}-${version}`, () => projectApi.points(projectId), T.pointsError);

  // 붙일 때 프로젝트 번호를 같이 줘서, 앞에 본 다른 프로젝트의 점은 지운다(이 프로젝트의 조회가 실패해도 남지 않게)
  useEffect(() => {
    if (!host.current) return;
    attachObsMap(host.current, projectId);
    return detachObsMap;
  }, [projectId]);
  useEffect(() => {
    if (pts.data) showObsPoints(projectId, pts.data.points);
  }, [projectId, pts.data]);

  const p = pts.data;
  return (
    <div className="projects-card projects-section">
      <div className="projects-section-h">
        <h2>{T.mapTitle} <small>· {T.mapSub}</small></h2>
        <span className="projects-legend">
          <i className="graded" />{T.legendGraded}
          <i />{T.legendOther}
        </span>
      </div>
      <div className="pick-map projects-map"><div ref={host} /></div>
      {pts.loading ? <p className="hint">{T.pointsLoading}</p>
        : pts.error ? <LoadError message={pts.error} retryLabel={T.retry} onRetry={pts.retry} />
        : p && (
          <p className="hint">
            {p.withCoordinates === 0 ? T.noPoints
              : p.withCoordinates > p.points.length ? T.pointsSome(p.withCoordinates, p.points.length) : T.pointsAll(p.withCoordinates)}
            {' '}{T.pointsPrivacy}
          </p>
        )}
    </div>
  );
}

function RecentTable({ detail }: { detail: ProjectDetail }) {
  return (
    <div className="projects-card projects-section">
      <div className="projects-section-h">
        <h2>{T.recentTitle} <small>· {T.recentSub}</small></h2>
      </div>
      {detail.recent.length === 0 ? (
        <p className="projects-empty">{T.noRecent}</p>
      ) : (
        <div className="projects-scroll">
          <table className="projects-tbl compact">
            <thead>
              <tr>
                <th scope="col">{T.colSpecies}</th>
                <th scope="col">{T.colGrade}</th>
                <th scope="col">{T.colObserved}</th>
                <th scope="col">{T.colCoord}</th>
                <th scope="col" className="r">{T.colUploadRow}</th>
              </tr>
            </thead>
            <tbody>
              {detail.recent.map(r => (
                <tr key={`${r.uploadNo}-${r.rowNo}`}>
                  <td>{r.speciesName}{!r.matched && <small className="muted"> · {T.unmatched}</small>}</td>
                  <td>{T.grade(r.grade) || <span className="muted">-</span>}</td>
                  <td className="num">{r.observedOn}</td>
                  <td className="num">
                    {r.lat != null && r.lng != null ? `${r.lat.toFixed(4)}, ${r.lng.toFixed(4)}` : <span className="muted">{T.noCoord}</span>}
                  </td>
                  <td className="num r">{r.uploadNo} · {r.rowNo}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
