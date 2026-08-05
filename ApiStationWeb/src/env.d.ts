/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_BACKEND_TARGET?: string;
  readonly VITE_LUBAN_RECONCILIATION_ENABLED?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
