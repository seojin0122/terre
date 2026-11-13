/**
 * 설정 화면 아래 줄의 상태 글. 오류 · 저장 실패는 알림(alert)으로, 나머지는 상태(status)로 읽힌다.
 * 저장값이 잘못된 상태(INVALID)에서 보이는 값은 서버의 대체값이라 '저장된 설정'이라고 하지 않는다
 */
export function settingsSaveState({ dirty, invalid, saveError }: { dirty: boolean; invalid: boolean; saveError: string | null }) {
  if (saveError) return { text: saveError, alert: true };
  if (dirty) return { text: '저장하지 않은 변경사항이 있습니다.', alert: false };
  if (invalid) return { text: '저장값에 문제가 있어 안전한 값을 보여 주고 있습니다.', alert: false };
  return { text: '저장된 설정입니다.', alert: false };
}
