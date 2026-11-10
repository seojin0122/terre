/** 입력이 바뀐 뒤 늦게 온 검색 응답을 버린다. begin 이 돌려준 함수는 그 검색이 아직 최신일 때만 참이다 */
export function latestOnly() {
  let current = 0;
  return {
    begin: () => {
      const n = ++current;
      return () => n === current;
    },
    /** 결과를 고른 뒤처럼 기다리던 응답을 모두 버린다 */
    cancel: () => { current++; },
  };
}
