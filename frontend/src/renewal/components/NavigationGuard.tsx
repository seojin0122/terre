// 앱 안의 모든 이동(메뉴 · 본문 링크 · 뒤로/앞으로 · 주소 바꾸기)을 한곳에서 막고, 저장하지 않은 입력이 있으면 묻는다.
// 생김새와 문구는 공통 확인 창(useLeaveGuard 의 ConfirmModal)과 같다.

import { useEffect } from 'react';
import { useBlocker } from 'react-router';
import { shouldBlockNavigation } from '../lib/unsaved';
import { LEAVE_BODY, LEAVE_TITLE } from './leaveCopy';

export function NavigationGuard() {
  const blocker = useBlocker(({ currentLocation, nextLocation }) => shouldBlockNavigation(currentLocation, nextLocation));
  const blocked = blocker.state === 'blocked';
  useEffect(() => {
    if (!blocked) return;
    const key = (e: KeyboardEvent) => { if (e.key === 'Escape') blocker.reset?.(); };
    document.addEventListener('keydown', key);
    return () => document.removeEventListener('keydown', key);
  }, [blocked, blocker]);
  if (!blocked) return null;
  const stay = () => blocker.reset?.();
  return (
    <div className="ovl leave-guard" onClick={e => { if (e.target === e.currentTarget) stay(); }}>
      <div className="mdl" role="alertdialog" aria-modal="true" aria-labelledby="leave-guard-t" aria-describedby="leave-guard-d">
        <button className="x" aria-label="닫기" onClick={stay}>✕</button>
        <h3 id="leave-guard-t">{LEAVE_TITLE}</h3><p className="s" id="leave-guard-d">{LEAVE_BODY}</p>
        <div className="btns"><button className="ghost" autoFocus onClick={stay}>취소</button>
          <button className="primary danger" onClick={() => blocker.proceed?.()}>이동</button></div>
      </div>
    </div>
  );
}
