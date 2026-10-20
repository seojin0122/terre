import { Link } from 'react-router';
import { usePageTitle } from './usePageTitle';

export function NotFound() {
  usePageTitle('페이지를 찾을 수 없습니다');
  return (
    <section className="page">
      <h1 className="page-title">페이지를 찾을 수 없습니다</h1>
      <p className="page-desc">주소가 바뀌었거나 없는 페이지입니다.</p>
      <Link to="/" className="btn">
        처음 화면으로
      </Link>
    </section>
  );
}
