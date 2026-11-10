// 빌드할 때 vite.config.ts 가 넣어 주는 값
declare const __APP_VERSION__: string;

interface ImportMetaEnv {
  /** 문서 근거 분석 연결: server · fixture. 그 외에는 메뉴를 보여 주지 않는다 */
  readonly VITE_DOCUMENT_ANALYSIS?: string;
}
