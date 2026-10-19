// 열린 프로젝트: 왼쪽 메뉴 아래에 "지금 무엇을 보고 있는지" 보여 준다.
// - 지도 · 진단 · 액션 · 보고서: 고른 사업장(컨설턴트는 "고객사 · 사업장")
// - 고객 프로젝트(컨설턴트): "고객사 · 대상지"
// 무엇을 골랐는지는 각 화면이 안다. 화면이 setOpenProject 로 알려 주고, 고른 게 없으면 "없음"이다.

import { createContext, useContext, useMemo, useState, type ReactNode } from 'react';

export interface OpenProject {
  /** 고객사 이름. 컨설턴트가 볼 때만 넣는다 */
  orgName?: string;
  /** 사업장 이름 또는 고객 프로젝트의 대상지 이름 */
  name: string;
}

interface OpenProjectState {
  openProject: OpenProject | null;
  setOpenProject: (p: OpenProject | null) => void;
}

const OpenProjectContext = createContext<OpenProjectState | null>(null);

/** Shell 이 감싼다. 로그아웃해서 Shell 이 사라지면 고른 것도 지워진다 */
export function OpenProjectProvider({ children }: { children: ReactNode }) {
  const [openProject, setOpenProject] = useState<OpenProject | null>(null);
  const value = useMemo(() => ({ openProject, setOpenProject }), [openProject]);
  return <OpenProjectContext.Provider value={value}>{children}</OpenProjectContext.Provider>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useOpenProject(): OpenProjectState {
  const state = useContext(OpenProjectContext);
  if (!state) throw new Error('useOpenProject 는 OpenProjectProvider 안에서만 쓸 수 있어요');
  return state;
}

/** "고객사 · 사업장" 또는 "사업장" */
// eslint-disable-next-line react-refresh/only-export-components
export function openProjectLabel(p: OpenProject): string {
  return p.orgName ? `${p.orgName} · ${p.name}` : p.name;
}
