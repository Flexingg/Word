package app.word.core.circles

import org.bitbucket.cowwoc.diffmatchpatch.DiffMatchPatch

/**
 * Live shared notes: the contract's 3-way merge (docs/circles-schema.md, "Write algorithm") with Google's
 * diff-match-patch, the same algorithm as the web. `base` is the body at the last synced rev, `local` the editor
 * text, `remote` the server body.
 */
object TextMerge {
    /** Applies my edits (base to local) onto the remote body, so concurrent edits in different places both survive. */
    fun merge3(base: String, local: String, remote: String): String {
        if (local == base) return remote
        if (remote == base || remote == local) return local
        val dmp = DiffMatchPatch()
        val patches = dmp.patchMake(base, local)
        val result = dmp.patchApply(patches, remote)
        val merged = result[0] as String
        val applied = result[1] as BooleanArray
        if (applied.all { it }) return merged
        // A hunk that could not be placed would silently drop my words: append what I inserted there instead.
        val lost = patches.filterIndexed { i, _ -> !applied[i] }
            .flatMap { p -> p.diffs.filter { it.operation == DiffMatchPatch.Operation.INSERT }.map { it.text } }
            .joinToString("")
        if (lost.isEmpty()) return merged
        return merged + (if (merged.isEmpty() || merged.endsWith("\n")) "" else "\n") + lost
    }

    /** What the save transaction writes, given the server's current rev and body: `rev = server.rev + 1`. */
    data class Resolved(val body: String, val rev: Int)

    fun resolveSave(baseRev: Int, base: String, local: String, serverRev: Int, serverBody: String): Resolved {
        val body = if (serverRev == baseRev) local else merge3(base, local, serverBody)
        return Resolved(body, serverRev + 1)
    }

    /** Maps a cursor offset in [before] to the matching offset in [after] through their diff. */
    fun mapCursor(before: String, after: String, cursor: Int): Int {
        if (before == after) return cursor.coerceIn(0, after.length)
        val dmp = DiffMatchPatch()
        val diffs = dmp.diffMain(before, after)
        dmp.diffCleanupSemantic(diffs)
        return dmp.diffXIndex(diffs, cursor.coerceIn(0, before.length)).coerceIn(0, after.length)
    }

    /** The editor's view of a note: [base] is the body at [baseRev], [text] what is on screen (maybe unsaved). */
    data class EditorState(val base: String, val baseRev: Int, val text: String, val selStart: Int, val selEnd: Int)

    /**
     * A remote snapshot reaches an editor that may hold unsaved typing. Returns the new state (merged text, cursor and
     * selection carried through the change), or null when the snapshot is not newer.
     */
    fun applyRemote(state: EditorState, remoteRev: Int, remoteBody: String): EditorState? {
        if (remoteRev <= state.baseRev) return null
        val text = merge3(state.base, state.text, remoteBody)
        return EditorState(remoteBody, remoteRev, text, mapCursor(state.text, text, state.selStart), mapCursor(state.text, text, state.selEnd))
    }
}

/** Presence of other members in a note: fresher than 60 s, editing, not me. */
object PresenceRules {
    const val TTL_MS = 60_000L
    const val BEAT_MS = 20_000L

    fun editingNow(rows: List<Presence>, me: String?, nowMs: Long): List<String> =
        rows.filter { it.uid != me && it.editing && (it.at == null || nowMs - it.at < TTL_MS) }.map { it.name.ifBlank { "Someone" } }

    fun label(names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> "${names[0]} is editing"
        2 -> "${names[0]} and ${names[1]} are editing"
        else -> "${names[0]} and ${names.size - 1} others are editing"
    }
}
