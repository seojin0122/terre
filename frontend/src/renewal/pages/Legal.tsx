// 로그인 없이 볼 수 있는 안내 문서(이용약관·개인정보 처리방침)와 없는 주소 안내

import { Link, useNavigate } from 'react-router';
import { PRIVACY, TERMS, type LegalDoc } from '../copy/legal';
import { Logo } from '../lib/format';

function DocPage({ doc }: { doc: LegalDoc }) {
  const nav = useNavigate();
  return (
    <div className="legal">
      <header className="legal-top">
        <Link to="/" className="brand"><Logo /><b>Terre</b></Link>
        <nav><Link to="/terms">이용약관</Link><Link to="/privacy">개인정보 처리방침</Link></nav>
      </header>
      <article className="legal-doc">
        <h1>{doc.title}</h1>
        <p className="legal-meta">시행일 {doc.effective}</p>
        <p>{doc.intro}</p>
        {doc.sections.map(s => (
          <section key={s.h}>
            <h2>{s.h}</h2>
            {s.p?.map(t => <p key={t}>{t}</p>)}
            {s.li && <ul>{s.li.map(t => <li key={t}>{t}</li>)}</ul>}
          </section>
        ))}
        <button className="ghost" onClick={() => (history.length > 1 ? nav(-1) : nav('/'))}>돌아가기</button>
      </article>
    </div>
  );
}

export const Terms = () => <DocPage doc={TERMS} />;
export const Privacy = () => <DocPage doc={PRIVACY} />;

export function NotFound() {
  return (
    <div className="legal">
      <div className="nf">
        <Logo size={40} />
        <h1>페이지를 찾을 수 없습니다</h1>
        <p>주소를 확인하거나 홈으로 이동하세요.</p>
        <Link to="/" className="primary sm">홈으로 이동</Link>
      </div>
    </div>
  );
}
