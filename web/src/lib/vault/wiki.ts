/**
 * The part of the wiki syntax the vault needs (inline `#tags` and the normal form used to compare them). The full port of
 * Android `WikiSyntax` lives in `lib/notes/wikiSyntax.ts`; this module only re-exports from it so there is one scanner.
 */
export { distinctNames, inlineTags, isTagChar, key, tagNames } from '../notes/wikiSyntax';
