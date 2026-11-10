// 지도 위 단계 패널: 진단 · 액션 · 보고서 화면을 지도(현황)와 같은 지도 위 패널에 띄울 때 쓴다(시안의 01~04 단계 화면).
// 패널 안에서는 사업장 고르기를 지도 위쪽 줄이 맡고, 화면은 한 줄로 쌓는다.

import { createContext, useContext, useEffect, useRef, type ReactNode } from 'react';
import { useLocation, useSearchParams } from 'react-router';

const PanelCtx = createContext(false);

/** 지도 위 패널 안이면 true */
export const useInPanel = () => useContext(PanelCtx);

export function InPanel({ children }: { children: ReactNode }) {
  const ref = useRef<HTMLDivElement>(null);
  const { pathname } = useLocation();
  const [sp] = useSearchParams();
  const site = sp.get('site');
  useEffect(() => { ref.current?.scrollTo({ top: 0 }); }, [pathname, site]);
  return <PanelCtx.Provider value={true}><div ref={ref} className="panel-b in-panel">{children}</div></PanelCtx.Provider>;
}
