// 고객 프로젝트(#67, 화면명세서 S-21 · 기능명세 F-25 · F-26). 컨설턴트 · 관리자만 연다(기업 담당자는 접근 거절).
//   ① 프로젝트 표: 고객사 · 대상지(읍면동) · 시작월 · 마지막 기록월 · 종 관측 기록 수. 줄마다 상세 열기(S-22) · 기록 올리기
//   ② 새 프로젝트: 실행 계약 중인 고객사 · 대상지 읍면동 · 시작월로 만든다
// 만들거나 올리기에 성공하면 목록을 다시 받는다(마지막 기록월은 서버가 정한 값으로만 보인다).
// 여기서 고르는 고객사는 새 프로젝트 창 안에서만 쓴다. 지도 · 진단 · 보고서의 고객 전환(#70)과는 따로다.

import { useState } from 'react';
import { Link } from 'react-router';
import { ApiError, projectApi, type Project } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { LoadError } from '../components/LoadError';
import { PROJECTS_TEXT as T } from '../copy/projects';
import { ProjectCreateModal } from './ProjectCreate';
import { ObservationUploadModal } from './ProjectObservationUpload';
import { usePageTitle } from './usePageTitle';
import '../styles/projects.css';

/** 목록 응답. 서버가 403 을 주면 오류가 아니라 접근 거절 화면을 보인다 */
type ListResult = { projects: Project[] } | { denied: true };

async function loadList(): Promise<ListResult> {
  try {
    return { projects: await projectApi.list() };
  } catch (e) {
    if (e instanceof ApiError && e.status === 403) return { denied: true };
    throw e;
  }
}

export function Projects() {
  usePageTitle(T.title);
  const list = useLoad('projects', loadList, T.loadError);
  const [creating, setCreating] = useState(false);
  const [uploading, setUploading] = useState<Project | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  if (list.data && 'denied' in list.data) return <ProjectsDenied />;
  const projects = list.data?.projects;

  return (
    <section className="page projects">
      <div className="projects-head">
        <div>
          <h1 className="page-title">{T.title}</h1>
          <p className="page-desc">{T.desc}</p>
        </div>
        <button type="button" className="btn primary" disabled={!projects} onClick={() => { setNotice(null); setCreating(true); }}>
          {T.newProject}
        </button>
      </div>

      {notice && <p className="projects-notice" role="status">{notice}</p>}

      <div className="projects-card">
        {list.loading ? (
          <p className="projects-empty">{T.loading}</p>
        ) : list.error ? (
          <LoadError message={list.error} retryLabel={T.retry} onRetry={list.retry} />
        ) : !projects?.length ? (
          <p className="projects-empty">{T.empty}</p>
        ) : (
          <div className="projects-scroll">
            <table className="projects-tbl">
              <thead>
                <tr>
                  <th scope="col">{T.colOrg}</th>
                  <th scope="col">{T.colRegion}</th>
                  <th scope="col">{T.colStart}</th>
                  <th scope="col">{T.colLast}</th>
                  <th scope="col" className="r">{T.colRecords}</th>
                  <th scope="col"><span className="sr-only">{T.open} · {T.upload}</span></th>
                </tr>
              </thead>
              <tbody>
                {projects.map(p => (
                  <tr key={p.id}>
                    <td><b>{p.orgName}</b></td>
                    <td>{p.regionName}</td>
                    <td className="num">{p.startMonth}</td>
                    <td className="num">{p.lastRecordMonth ?? <span className="muted">{T.noRecord}</span>}</td>
                    <td className="num r">{T.rows(p.records)}</td>
                    <td className="r projects-acts">
                      <Link className="btn" to={`/projects/${p.id}`} aria-label={T.openFor(p.orgName, p.regionName)}>{T.open}</Link>
                      <button type="button" className="btn" aria-label={T.uploadFor(p.orgName, p.regionName)}
                        onClick={() => { setNotice(null); setUploading(p); }}>
                        {T.upload}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {/* 창은 목록 바깥에 둔다. 목록을 다시 받는 동안(loading)에도 창과 결과가 사라지지 않게 */}
      {creating && (
        <ProjectCreateModal onClose={() => setCreating(false)}
          onCreated={p => {
            setCreating(false);
            setNotice(T.created(p.orgName, p.regionName));
            list.retry();
          }} />
      )}
      {uploading && <ObservationUploadModal project={uploading} onClose={() => setUploading(null)} onUploaded={list.retry} />}
    </section>
  );
}

/** 접근 거절. 기업 담당자가 주소로 들어오거나 서버가 403 을 줄 때 */
export function ProjectsDenied() {
  usePageTitle(T.deniedTitle);
  return (
    <section className="page">
      <h1 className="page-title">{T.deniedTitle}</h1>
      <p className="page-desc">{T.deniedDesc}</p>
      <Link to="/" className="btn">{T.deniedHome}</Link>
    </section>
  );
}
