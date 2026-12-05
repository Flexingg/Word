package app.word.core.markdown

/** Which files and folders of the vault the two-way sync never reads. */
object VaultIgnore {
    /** Notes bigger than this are skipped; a vault folder may hold anything. */
    const val MAX_FILE_BYTES = 1_000_000L

    private val TEMP_SUFFIXES = listOf("~", ".tmp", ".temp", ".swp", ".swo", ".swx", ".part", ".crdownload")
    private val CONFLICT_COPY = Regex(" \\(conflict \\d{4}-\\d{2}-\\d{2} \\d{4}\\)\\.md$")

    /** `.obsidian`, `.git`, `.stfolder`, `.trash` and every other dot folder. */
    fun isIgnoredDir(name: String) = name.startsWith(".")

    /** Name of the conflict copy of [path] written when both sides changed. */
    fun conflictPath(path: String, stamp: String) = path.removeSuffix(".md") + " (conflict $stamp).md"

    /** Whether a file name is something that could be a note: `.md`, not hidden, not a temp, partial or conflict file. */
    fun isNoteFile(name: String): Boolean {
        if (!name.endsWith(".md", ignoreCase = true) || name.startsWith(".") || name.startsWith("~$")) return false
        if (TEMP_SUFFIXES.any { name.endsWith(it, ignoreCase = true) } || name.contains(".sync-conflict-")) return false
        return !CONFLICT_COPY.containsMatchIn(name)
    }

    /** [isNoteFile] for a vault-relative path that must also not sit inside an ignored folder. */
    fun isNotePath(path: String): Boolean {
        val parts = path.split('/')
        return parts.dropLast(1).none(::isIgnoredDir) && isNoteFile(parts.last())
    }
}
