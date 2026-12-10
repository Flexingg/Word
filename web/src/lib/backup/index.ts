/** Backup & restore in the `word-backup` format shared with Android. See `plan.ts` for the merge rules and `build.ts` for the mapping. */
export { BACKUP_FORMAT, BACKUP_VERSION, MAX_BACKUP_BYTES, BackupError, type BackupFile, type RestoreMode } from './types';
export { decodeBackup, encodeBackup } from './codec';
export { buildBackup, backupFilename } from './build';
export { planRestore, summarize, type RestorePlan, type TypeCount, type WriteOp } from './plan';
export { inspectBackupText, type Inspected, type PreviewRow } from './inspect';
export { exportBackupFile, runRestore, executePlan, loadAllDocs, type RestoreOutcome, type RestoreProgress } from './restore';
