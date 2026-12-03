/** Data layer entry point: `import { useCollection, useWriter, useSettings, ... } from '../../data'`. */
export * from './schema';
export * from './hooks';
export { put, patch, remove, subscribe, converterFor, collectionRef } from './collection';
export type { WriteResult } from './collection';
export * from './settings';
export { useNotes, createNote, updateNote, deleteNote, subscribeNotes } from './notes';
export { codecs, defineCodec, parseMeta } from './codec';
