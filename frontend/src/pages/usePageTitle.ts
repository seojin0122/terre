import { useEffect } from 'react';

/** 브라우저 탭 제목: "지도 · Terre" */
export function usePageTitle(title: string) {
  useEffect(() => {
    document.title = `${title} · Terre`;
  }, [title]);
}
