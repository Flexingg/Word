package app.word.core.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.word.core.database.user.UserDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.doubleOrNull

fun newDb(): UserDatabase =
    UserDatabase.builder(ApplicationProvider.getApplicationContext<Context>(), null).allowMainThreadQueries().build()

fun fixtureText(name: String): String =
    checkNotNull(object {}.javaClass.classLoader!!.getResourceAsStream("fixtures/$name")) { "missing fixture $name" }
        .bufferedReader().readText()

/** JSON -> Kotlin values the way the Firestore SDK would hand them over (whole numbers as Long). */
fun JsonElement.toKotlin(): Any? = when (this) {
    is JsonNull -> null
    is JsonObject -> if (size == 1 && containsKey("__ts")) this["__ts"]!!.toKotlin() else mapValues { it.value.toKotlin() }
    is JsonArray -> map { it.toKotlin() }
    is JsonPrimitive -> if (isString) content else booleanOrNull ?: longOrNull ?: doubleOrNull
}

class FixtureDoc(val id: String, val fields: Map<String, Any?>) {
    val created: Long? get() = (fields["created"] as? Long)
    val updated: Long get() = fields["updated"] as Long
    val deleted: Boolean get() = fields["deleted"] as Boolean
    val data: Map<String, Any?> get() = fields - "created" - "updated" - "deleted"
}

fun loadFixture(collection: String): List<FixtureDoc> =
    (Json.parseToJsonElement(fixtureText("$collection.json")) as JsonArray).map {
        val o = it as JsonObject
        @Suppress("UNCHECKED_CAST")
        FixtureDoc((o["id"] as JsonPrimitive).content, o["fields"]!!.toKotlin() as Map<String, Any?>)
    }

/** In-memory stand-in for Firestore: server time is a counter. */
class FakeRemote : RemoteStore {
    val docs = HashMap<String, MutableMap<String, RemoteDoc>>()
    val writes = ArrayList<RemoteWrite>()
    var serverTime = 1_000_000_000_000L
    var failWrites = false

    private fun tick(): Long { serverTime += 1000; return serverTime }

    /** A document written from "elsewhere" (the web) in the web shape. */
    fun putWeb(collection: String, id: String, fields: Map<String, Any?>, deleted: Boolean = false, created: Long? = null) {
        val t = tick()
        docs.getOrPut(collection) { HashMap() }[id] = RemoteDoc(id, fields, created ?: t, t, deleted)
    }

    fun get(collection: String, id: String): RemoteDoc? = docs[collection]?.get(id)

    override suspend fun fetchChanged(collection: String, sinceMs: Long) =
        docs[collection].orEmpty().values.filter { it.updated > sinceMs }.sortedBy { it.updated }

    override suspend fun write(writes: List<RemoteWrite>) {
        if (failWrites) error("offline")
        for (w in writes) {
            this.writes += w
            val old = get(w.collection, w.id)
            val merged = LinkedHashMap(old?.fields.orEmpty())
            for ((k, v) in w.fields) if (v == null) merged.remove(k) else merged[k] = v
            docs.getOrPut(w.collection) { HashMap() }[w.id] = RemoteDoc(w.id, merged, w.created ?: old?.created, tick(), w.deleted)
        }
    }

    override fun listen(collection: String, sinceMs: Long, onDocs: (List<RemoteDoc>) -> Unit, onError: (Throwable) -> Unit) = AutoCloseable { }
    var settings: MutableMap<String, Any?>? = null
    override suspend fun readSettings() = settings
    override fun listenSettings(onChange: (Map<String, Any?>) -> Unit, onError: (Throwable) -> Unit) = AutoCloseable { }
    override suspend fun mergeSettings(fields: Map<String, Any?>) {
        val s = settings ?: LinkedHashMap<String, Any?>().also { settings = it }
        for ((k, v) in fields) {
            @Suppress("UNCHECKED_CAST")
            if (v is Map<*, *>) ((s.getOrPut(k) { LinkedHashMap<String, Any?>() }) as MutableMap<String, Any?>).putAll(v as Map<String, Any?>) else s[k] = v
        }
    }
    override suspend fun ensureProfile(profile: Profile) = Unit
}
