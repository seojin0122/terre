import { useState } from 'react';
import { bindApiToCurrentSession } from './api';

/** 다시 마운트된 새 양식만 새 계정의 쓰기 권한을 받는다. */
export function useBoundApi() {
  const [bound] = useState(bindApiToCurrentSession);
  return bound;
}
