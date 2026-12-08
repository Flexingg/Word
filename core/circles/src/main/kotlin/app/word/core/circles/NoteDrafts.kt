package app.word.core.circles

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * An unsaved shared-note edit, kept on disk so it survives the app being killed. [base] and [baseRev] are the body
 * and rev the edit started from (what the 3-way merge needs), [text] the editor text, [title] the title in the field
 * and [savedTitle] the title the server last had.
 */
data class NoteDraft(val cid: String, val nid: String, val base: String, val baseRev: Int, val text: String, val title: String, val savedTitle: String) {
    val titleChanged: Boolean get() = title.trim() != savedTitle
    val dirty: Boolean get() = text != base || titleChanged
}

/** Drafts as small JSON files under `filesDir/circle-drafts`, one per note; written atomically (temp file, then rename). */
@Singleton
class NoteDraftStore(private val dir: File) {
    @Inject constructor(@ApplicationContext context: Context) : this(File(context.filesDir, "circle-drafts"))

    private fun file(cid: String, nid: String) = File(dir, "${safe(cid)}__${safe(nid)}.json")
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9_-]"), "_")

    @Synchronized fun save(d: NoteDraft) {
        dir.mkdirs()
        val json = buildJsonObject {
            put("cid", d.cid); put("nid", d.nid); put("base", d.base); put("baseRev", d.baseRev)
            put("text", d.text); put("title", d.title); put("savedTitle", d.savedTitle)
        }.toString()
        val f = file(d.cid, d.nid)
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    @Synchronized fun load(cid: String, nid: String): NoteDraft? = read(file(cid, nid))

    @Synchronized fun delete(cid: String, nid: String) { file(cid, nid).delete() }

    /** Every draft on disk (to resume their saves after a restart). */
    @Synchronized fun list(): List<NoteDraft> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull(::read)

    private fun read(f: File): NoteDraft? = runCatching {
        if (!f.exists()) return null
        val o: JsonObject = Json.parseToJsonElement(f.readText()).jsonObject
        NoteDraft(
            o.getValue("cid").jsonPrimitive.content, o.getValue("nid").jsonPrimitive.content, o.getValue("base").jsonPrimitive.content,
            o.getValue("baseRev").jsonPrimitive.int, o.getValue("text").jsonPrimitive.content,
            o["title"]?.jsonPrimitive?.contentOrNull ?: "", o["savedTitle"]?.jsonPrimitive?.contentOrNull ?: "",
        )
    }.getOrNull()
}

/** What the editor shows when a note is reopened while a draft exists. */
object DraftRecovery {
    /**
     * The merge that retries a draft's save: the contract's transaction rule with the draft's own base. If the server
     * still has [NoteDraft.baseRev] the text is written as is; otherwise it is 3-way merged onto the server body.
     */
    fun resolve(d: NoteDraft, serverRev: Int, serverBody: String): TextMerge.Resolved = TextMerge.resolveSave(d.baseRev, d.base, d.text, serverRev, serverBody)

    /** The editor state for reopening: the draft text, merged with a newer server body when there is one. */
    fun restore(d: NoteDraft, serverRev: Int?, serverBody: String?): TextMerge.EditorState {
        val start = TextMerge.EditorState(d.base, d.baseRev, d.text, d.text.length, d.text.length)
        return if (serverRev != null && serverBody != null) TextMerge.applyRemote(start, serverRev, serverBody) ?: start else start
    }
}

/** A one-shot, network-constrained job per note, so a draft syncs even when the note is not reopened. */
class NoteDraftWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val cid = inputData.getString("cid") ?: return Result.success()
        val nid = inputData.getString("nid") ?: return Result.success()
        val repo = EntryPointAccessors.fromApplication(applicationContext, CirclesEntryPoint::class.java).circlesRepository()
        if (!repo.available || repo.me == null) return Result.success()
        return if (repo.flushDraft(cid, nid).isSuccess) Result.success() else Result.retry()
    }
}

object NoteDraftSync {
    fun schedule(context: Context, cid: String, nid: String) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "circle-draft-$cid-$nid", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<NoteDraftWorker>()
                .setInputData(workDataOf("cid" to cid, "nid" to nid))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build(),
        )
    }
}
