import { MarkdownImporter } from './markdown';
import { OsisImporter } from './osis';
import { SwordImporter } from './sword/importer';
import { UsfmImporter } from './usfm';
import { ImportException, extensionOf, type ImportSource, type ModuleImporter, type ModuleSink, type Progress } from './types';

/** Picks the importer for a file by its name and a peek at its content. Port of Android `ModuleImporters.kt`. */
// Order matters: a zip may be SWORD, USFM or OSIS, so the most specific check goes first.
const all: readonly ModuleImporter[] = [new SwordImporter(), new UsfmImporter(), new OsisImporter(), new MarkdownImporter()];

export const findImporter = (source: ImportSource): ModuleImporter | undefined => all.find((i) => i.accepts(source));

export async function importSource(source: ImportSource, sink: ModuleSink, progress: Progress): Promise<void> {
  const importer = findImporter(source);
  if (!importer) {
    throw new ImportException(
      extensionOf(source.name) === 'epub'
        ? `${source.name} is an EPUB book: add it under Books in the menu. The library imports SWORD modules (.zip), USFM (.usfm, .sfm or a .zip of them), OSIS (.xml, .osis) and Markdown or text books (.md, .txt).`
        : `${source.name} is not a format Word can import. Use a SWORD module (.zip), USFM (.usfm, .sfm or a .zip of them), OSIS (.xml, .osis) or a Markdown or text book (.md, .txt).`,
    );
  }
  await importer.import(source, sink, progress);
}
