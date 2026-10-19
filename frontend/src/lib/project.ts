// 열린 프로젝트: 지금 보고 있는 지도 · 진단 · 액션 · 보고서가 어느 프로젝트의 것인지.
// - 기업 담당자: 자기 기업이 늘 열려 있다
// - 컨설턴트: 고객 프로젝트를 열면(/projects/:projectId/...) 그 프로젝트가 열린다

import { useEffect, useState } from 'react';
import { useMatch } from 'react-router';
import { api, type Project } from './api';
import { useAuth } from './auth';

export type OpenProject =
  | { state: 'none' }
  | { state: 'loading' }
  | { state: 'error'; message: string }
  | { state: 'open'; id: number; name: string };

export function useOpenProject(): OpenProject {
  const { me } = useAuth();
  const match = useMatch('/projects/:projectId/*');
  const projectId = me?.role === 'CONSULTANT' && match ? Number(match.params.projectId) : null;
  const [loaded, setLoaded] = useState<{ id: number; result: OpenProject } | null>(null);

  useEffect(() => {
    if (projectId === null || Number.isNaN(projectId)) return;
    let alive = true;
    api
      .get<Project>(`/projects/${projectId}`)
      .then(p => ({ state: 'open', id: p.id, name: p.name }) as const)
      .catch((e: Error) => ({ state: 'error', message: e.message }) as const)
      .then(result => alive && setLoaded({ id: projectId, result }));
    return () => {
      alive = false;
    };
  }, [projectId]);

  if (me?.role === 'CORP' && me.org) return { state: 'open', id: me.org.id, name: me.org.name };
  if (projectId === null) return { state: 'none' };
  if (Number.isNaN(projectId)) return { state: 'error', message: '프로젝트를 찾을 수 없어요.' };
  return loaded?.id === projectId ? loaded.result : { state: 'loading' };
}
