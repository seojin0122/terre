/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 'true' 면 개발용 가짜 API(lib/mockApi.ts)를 쓴다 */
  readonly VITE_MOCK_API?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
