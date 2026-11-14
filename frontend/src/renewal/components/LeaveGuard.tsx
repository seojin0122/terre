// 저장하지 않은 입력 지키기(화면 안 동작).
// 주소가 바뀌는 이동은 NavigationGuard 가 한곳에서 막는다. 여기서는 주소 이동 없이 입력 카드를 없애는 동작
// (진단 이력 보기 · 사업장 바꾸기 전 지역 정리 · 로그아웃) 앞에서 묻는다.

import { useCallback } from 'react';
import { useUI } from '../lib/ui';
import { hasUnsavedChanges, runConfirmed } from '../lib/unsaved';
import { ConfirmModal } from './Modals';
import { LEAVE_BODY, LEAVE_TITLE } from './leaveCopy';

export function useLeaveGuard() {
  const ui = useUI(true);
  return useCallback((proceed: () => void) => {
    if (!ui || !hasUnsavedChanges()) return proceed();
    // 확인한 동작 안의 이동은 공통 차단이 다시 묻지 않는다. 입력 표시는 지우지 않는다(입력 화면이 실제로 사라질 때 지워진다)
    ui.openModal(<ConfirmModal title={LEAVE_TITLE} body={LEAVE_BODY} ok="이동" onOk={() => runConfirmed(proceed)} />);
  }, [ui]);
}
