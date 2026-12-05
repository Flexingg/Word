package app.word.core.modules

import app.word.core.modules.markdown.MarkdownImporter
import app.word.core.modules.osis.OsisImporter
import app.word.core.modules.sword.SwordImporter
import app.word.core.modules.usfm.UsfmImporter
import java.io.File

/** Picks the importer for a file by its name and a peek at its content. */
class ModuleImporters(scratch: File) {
    // Order matters: a zip may be SWORD, USFM or OSIS, so the most specific check goes first.
    private val all: List<ModuleImporter> = listOf(
        SwordImporter(scratch), UsfmImporter(), OsisImporter(), MarkdownImporter(),
    )

    fun find(source: ImportSource): ModuleImporter? = all.firstOrNull { it.accepts(source) }

    fun import(source: ImportSource, sink: ModuleSink, progress: Progress) {
        val importer = find(source) ?: throw ImportException(
            "${source.displayName} is not a format Word can import. Use a SWORD module (.zip), USFM (.usfm, .sfm or a .zip of them), " +
                "OSIS (.xml, .osis) or a document (.md, .txt).",
        )
        importer.import(source, sink, progress)
    }
}
