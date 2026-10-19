// 이용약관(/terms) · 개인정보 처리방침(/privacy). 가입 전에 읽는 페이지라 로그인 없이 열린다.
// 문구는 copy/legal.ts 에 있고, 이 화면은 그리기만 한다.

import { Link } from 'react-router';
import { ConflictNotice } from '../components/ConflictNotice';
import { LEGAL_DOCS, LEGAL_DRAFT, LEGAL_DRAFT_LABEL, LEGAL_EFFECTIVE_DATE, LEGAL_VERSION } from '../copy/legal';
import { usePageTitle } from './usePageTitle';

type DocKey = keyof typeof LEGAL_DOCS;

const DOC_PATHS: Record<DocKey, string> = { terms: '/terms', privacy: '/privacy' };

export function Legal({ doc }: { doc: DocKey }) {
  const { title, sections } = LEGAL_DOCS[doc];
  usePageTitle(title);

  return (
    <div className="legal">
      <header className="legal-top">
        <Link to="/" className="login-brand">
          Terre
        </Link>
        <nav className="login-tabs" aria-label="약관 문서">
          {(Object.keys(LEGAL_DOCS) as DocKey[]).map(key => (
            <Link key={key} to={DOC_PATHS[key]} replace aria-current={key === doc ? 'page' : undefined}>
              {LEGAL_DOCS[key].title}
            </Link>
          ))}
        </nav>
      </header>

      <article className="legal-doc">
        <h1 className="page-title">
          {title}
          {LEGAL_DRAFT && <span className="badge">{LEGAL_DRAFT_LABEL}</span>}
        </h1>
        <p className="legal-meta">
          버전 {LEGAL_VERSION} · 시행일 {LEGAL_EFFECTIVE_DATE}
        </p>
        {sections.map(s => (
          <section key={s.title}>
            <h2>{s.title}</h2>
            {s.body.map(p => (
              <p key={p}>{p}</p>
            ))}
            {s.conflictNotice && <ConflictNotice />}
          </section>
        ))}
      </article>
    </div>
  );
}
