// 아직 내용이 없는 메뉴 화면의 자리. 각 화면 작업에서 App.tsx 의 element 를 진짜 화면으로 바꾼다.

import { usePageTitle } from './usePageTitle';

export function Blank({ title, desc }: { title: string; desc: string }) {
  usePageTitle(title);
  return (
    <section className="page">
      <h1 className="page-title">{title}</h1>
      <p className="page-desc">{desc}</p>
    </section>
  );
}
