const seoulTime = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
});

/** API의 Z·UTC 오프셋을 해석한 뒤 한국 시각으로 표시한다. 저장된 시각은 바꾸지 않는다. */
export function displayDateTime(value: string | null | undefined): string {
  if (!value?.trim()) return '시각 정보 없음';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '시각 정보 없음';
  const parts = Object.fromEntries(seoulTime.formatToParts(date).map(part => [part.type, part.value]));
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`;
}
