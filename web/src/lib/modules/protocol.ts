import type { ModuleInfo } from './types';

export type Request =
  | { op: 'import'; name: string; data: ArrayBuffer }
  | { op: 'importLibrary'; data: ArrayBuffer }
  | { op: 'exportLibrary' };

export type Reply =
  | { id: number; progress: number }
  | { id: number; ok: true; result: ModuleInfo | ModuleInfo[] | { data: ArrayBuffer; count: number } }
  | { id: number; ok: false; error: string };
