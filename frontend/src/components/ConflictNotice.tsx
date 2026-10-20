// 이해상충 고지 상자. 보고서 화면과 이용약관이 모두 이 컴포넌트를 써서 같은 문구가 보이게 한다.

import { CONFLICT_NOTICE } from '../copy/legal';

export function ConflictNotice() {
  return (
    <aside className="conflict-notice" aria-label={CONFLICT_NOTICE.title}>
      <b>{CONFLICT_NOTICE.title}</b>
      {CONFLICT_NOTICE.body.map(p => (
        <p key={p}>{p}</p>
      ))}
    </aside>
  );
}
