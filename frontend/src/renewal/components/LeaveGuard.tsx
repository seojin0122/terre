// 저장하지 않은 입력이 있을 때 이동 전에 한 번 묻는다. 입력이 없으면 바로 이동한다.

import { useCallback } from 'react';
import { useUI } from '../lib/ui';
import { discardUnsavedChanges, hasUnsavedChanges } from '../lib/unsaved';
import { ConfirmModal } from './Modals';

export function useLeaveGuard() {
  const ui = useUI(true);
  return useCallback((proceed: () => void) => {
    if (!ui || !hasUnsavedChanges()) return proceed();
    ui.openModal(<ConfirmModal title="저장하지 않은 입력이 있습니다" body="이동하면 입력한 내용이 사라집니다. 저장하려면 취소를 누르세요." ok="이동"
      onOk={() => { discardUnsavedChanges(); proceed(); }} />);
  }, [ui]);
}
