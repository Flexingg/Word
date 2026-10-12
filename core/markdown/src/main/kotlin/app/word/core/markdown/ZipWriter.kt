package app.word.core.markdown

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ZipWriter {
    /** Writes [files] (path to content) below a top level `Word/` folder. Deterministic order and timestamps. */
    fun write(out: OutputStream, files: Map<String, String>) {
        ZipOutputStream(out).use { zip ->
            for ((path, content) in files.toSortedMap()) {
                val e = ZipEntry("${NoteExporter.ROOT}/$path")
                e.time = 0L
                zip.putNextEntry(e)
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }
}
