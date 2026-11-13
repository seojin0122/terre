// 저장하지 않은 입력: 메뉴 이동 · 고객사 · 사업장 바꾸기로 조용히 사라지지 않게 화면이 알린다.
// 화면은 useUnsavedChanges(입력이 바뀌었는지)만 부르고, 이동하는 쪽(메뉴 · 고르기 칸)이 hasUnsavedChanges 로 묻는다.

import { useEffect, useId } from 'react';

const dirty = new Set<string>();

export const hasUnsavedChanges = () => dirty.size > 0;
/** 이동을 확인받은 뒤 부른다(떠나는 화면의 표시를 지운다) */
export const discardUnsavedChanges = () => dirty.clear();

function beforeUnload(e: BeforeUnloadEvent) {
  if (!hasUnsavedChanges()) return;
  e.preventDefault();
  e.returnValue = '';
}

export function markUnsaved(id: string, changed: boolean) {
  if (changed) dirty.add(id); else dirty.delete(id);
  if (typeof window === 'undefined') return;
  window.removeEventListener('beforeunload', beforeUnload);
  if (dirty.size) window.addEventListener('beforeunload', beforeUnload);
}

/** 입력 화면: 저장하지 않은 변경이 있으면 true 를 넘긴다(새로고침 · 탭 닫기도 브라우저가 한 번 묻는다) */
export function useUnsavedChanges(changed: boolean) {
  const id = useId();
  useEffect(() => {
    markUnsaved(id, changed);
    return () => markUnsaved(id, false);
  }, [id, changed]);
}
