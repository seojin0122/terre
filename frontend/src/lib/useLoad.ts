// 화면이 서버 값을 받을 때 쓰는 작은 도우미: 불러오는 중 · 오류 · 다시 시도.

import { useEffect, useState } from 'react';
import { ApiError } from './api';

/**
 * key 가 바뀌면 다시 받는다. 오류가 ApiError 가 아니면 fallback 문구. 지금 key 의 결과가 오기 전에는 loading.
 * effect 안에서 상태를 바로 지우지 않고, 결과에 key 를 붙여 지금 것인지 가린다.
 */
export function useLoad<T>(key: string, load: () => Promise<T>, fallback: string) {
  const [res, setRes] = useState<{ key: string; data?: T; error?: string } | null>(null);
  const [version, setVersion] = useState(0);
  const full = `${key}#${version}`;
  useEffect(() => {
    let live = true;
    load()
      .then(data => live && setRes({ key: full, data }))
      .catch(e => live && setRes({ key: full, error: e instanceof ApiError ? e.message : fallback }));
    return () => {
      live = false;
    };
    // load 는 key 에 따라 바뀌므로 key 로만 다시 받는다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [full]);
  const done = res?.key === full ? res : null;
  return { data: done?.data, error: done?.error, loading: !done, retry: () => setVersion(v => v + 1) };
}
