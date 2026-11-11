// 화면에서 데이터 한 덩어리를 불러오고, 바뀌면 다시 불러오는 작은 도우미

import { useCallback, useEffect, useState, type SetStateAction } from 'react';
import { ApiError } from './api';

export function useLoad<T>(fn: () => Promise<T>, deps: unknown[] = []) {
  const [inputs, setInputs] = useState(deps);
  const [version, setVersion] = useState(0);
  const [result, setResult] = useState<{ inputs: unknown[]; version: number; data: T | null; error: string | null; errorCode?: string } | null>(null);
  // 입력이 달라진 렌더에서 바로 이전 결과를 분리한다. effect에서 화면 상태를 다시 지우지 않는다.
  if (inputs.length !== deps.length || inputs.some((v, i) => !Object.is(v, deps[i]))) setInputs(deps);
  useEffect(() => {
    let live = true;
    fn().then(data => {
      if (live) setResult({ inputs, version, data, error: null });
    }).catch(e => {
      if (live) setResult(previous => ({ inputs, version, data: previous?.inputs === inputs ? previous.data : null,
        error: e instanceof ApiError ? e.message : '자료를 불러오지 못했습니다. 다시 시도하세요.',
        // 화면이 실패와 권한 제한(예: REPORT_PRIVATE_EVIDENCE)을 나눠 보일 수 있게 서버 오류 코드를 함께 둔다
        errorCode: e instanceof ApiError ? e.code : undefined }));
    });
    return () => { live = false; };
    // fn의 캡처 값은 호출부가 지정한 inputs가 바뀔 때 다시 읽는다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [inputs, version]);
  const reload = useCallback(() => setVersion(v => v + 1), []);
  const data = result?.inputs === inputs ? result.data : null;
  const setData = (action: SetStateAction<T | null>) => setResult(previous => ({ inputs, version,
    data: typeof action === 'function' ? (action as (value: T | null) => T | null)(previous?.inputs === inputs ? previous.data : null) : action, error: null }));
  const now = result && result.inputs === inputs && result.version === version ? result : null;
  return { data, error: now ? now.error : null, errorCode: now?.errorCode,
    loading: result?.inputs !== inputs || result.version !== version, reload, setData };
}
