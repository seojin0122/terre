// 고객 프로젝트 목록(컨설턴트). 하나를 열면 그 프로젝트의 지도 · 진단 · 액션 · 보고서 메뉴가 나온다.

import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { api, type Project } from '../lib/api';
import { usePageTitle } from './usePageTitle';

export function Projects() {
  usePageTitle('고객 프로젝트');
  const [projects, setProjects] = useState<Project[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api
      .get<Project[]>('/projects')
      .then(setProjects)
      .catch((e: Error) => setError(e.message));
  }, []);

  return (
    <section className="page">
      <h1 className="page-title">고객 프로젝트</h1>
      <p className="page-desc">맡은 고객사의 프로젝트를 열어 진행 상황을 봐요.</p>
      {error && <p className="form-error">{error}</p>}
      {!error && !projects && <p className="page-desc">불러오는 중…</p>}
      {projects && projects.length === 0 && <p className="page-desc">맡은 프로젝트가 없어요.</p>}
      {projects && projects.length > 0 && (
        <ul className="card-list">
          {projects.map(p => (
            <li key={p.id}>
              <Link to={`/projects/${p.id}/map`} className="card">
                <b>{p.name}</b>
                <span>{p.orgName}</span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
