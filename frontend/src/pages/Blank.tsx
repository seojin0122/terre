// 아직 내용이 없는 메뉴 화면의 자리. 각 화면 작업에서 App.tsx 의 element 를 진짜 화면으로 바꾼다.

import type { ReactNode } from 'react';
import { usePageTitle } from './usePageTitle';

/** children 은 빈 자리에도 미리 보여야 하는 것(예: 보고서의 이해상충 고지) */
export function Blank({ title, desc, children }: { title: string; desc: string; children?: ReactNode }) {
  usePageTitle(title);
  return (
    <section className="page">
      <h1 className="page-title">{title}</h1>
      <p className="page-desc">{desc}</p>
      {children}
    </section>
  );
}
