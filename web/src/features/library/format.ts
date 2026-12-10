import type { ModuleInfo, ModuleType } from '../../lib/modules/types';

export const TYPE_LABEL: Record<ModuleType, string> = { BIBLE: 'Translation', COMMENTARY: 'Commentary', BOOK: 'Book' };
export const TYPE_HEADING: Record<ModuleType, string> = { BIBLE: 'Translations', COMMENTARY: 'Commentaries', BOOK: 'Books' };

export function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(bytes < 10 * 1024 * 1024 ? 1 : 0)} MB`;
}

/** "Translation · en · 4.2 MB · 31102 verses" */
export function moduleSummary(m: ModuleInfo): string {
  const count = m.type === 'BOOK' ? `${m.entryCount} ${m.entryCount === 1 ? 'section' : 'sections'}` : `${m.entryCount.toLocaleString('en-US')} ${m.type === 'BIBLE' ? 'verses' : 'entries'}`;
  return [TYPE_LABEL[m.type], m.language, formatSize(m.sizeBytes), count].filter(Boolean).join(' · ');
}
