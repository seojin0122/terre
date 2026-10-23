// useLoad 와 같이 쓰는 작은 도우미: 같은 범위를 다시 받는 동안 앞서 받은 값을 그대로 보여 준다.
// 저장 뒤 다시 받을 때 화면이 "불러오는 중"으로 바뀌어 펼친 항목이 접히지 않게 한다.

import { useState } from 'react';

/** scope 가 같고 loading 이면 마지막으로 받은 값을 돌려준다. scope 가 바뀌면(다른 공시 기준 · 기업) 버린다 */
export function useKeep<T>(scope: string, data: T | undefined, loading: boolean): T | undefined {
  const [kept, setKept] = useState<{ scope: string; data: T } | null>(null);
  // 새 값이 오면 바로 기억한다(렌더 중 갱신: 값이 같아지면 다시 부르지 않는다)
  if (data !== undefined && (kept?.data !== data || kept.scope !== scope)) setKept({ scope, data });
  if (data !== undefined) return data;
  return loading && kept?.scope === scope ? kept.data : undefined;
}
