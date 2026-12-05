package app.word.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Markdown vault sync state. [treeUri] is the SAF tree the user picked (permission persisted);
 * [aggregateHashes] remembers the hash of every Highlights / Bookmarks / README file we wrote. [twoWay] reads edits
 * made in the folder back into the app (Labs only; on by default). The last* counters describe the last sync.
 */
data class VaultSettings(
    val treeUri: String? = null,
    val enabled: Boolean = false,
    val lastSyncMs: Long = 0L,
    val lastStatus: String = "",
    val aggregateHashes: Map<String, String> = emptyMap(),
    val twoWay: Boolean = true,
    val lastImported: Int = 0,
    val lastExported: Int = 0,
    val lastConflicts: Int = 0,
    val lastErrors: Int = 0,
) {
    val configured get() = treeUri != null
}

@Singleton
class VaultSettingsRepository @Inject constructor(@VaultStore private val store: DataStore<Preferences>) {
    private val json = Json
    private val mapSer = MapSerializer(String.serializer(), String.serializer())

    val settings: Flow<VaultSettings> = store.data.map { p ->
        VaultSettings(
            treeUri = p[TREE],
            enabled = p[ENABLED] ?: false,
            lastSyncMs = p[LAST_SYNC] ?: 0L,
            lastStatus = p[STATUS] ?: "",
            twoWay = p[TWO_WAY] ?: true,
            lastImported = p[LAST_IMPORTED] ?: 0,
            lastExported = p[LAST_EXPORTED] ?: 0,
            lastConflicts = p[LAST_CONFLICTS] ?: 0,
            lastErrors = p[LAST_ERRORS] ?: 0,
            aggregateHashes = p[AGG]?.let { runCatching { json.decodeFromString(mapSer, it) }.getOrNull() } ?: emptyMap(),
        )
    }

    suspend fun current(): VaultSettings = settings.first()

    /** Picks a new vault folder; the manifest is reset because it described the old folder. */
    suspend fun setTree(uri: String?) = store.edit {
        if (uri == null) it.remove(TREE) else it[TREE] = uri
        it.remove(AGG)
        it.remove(STATUS)
        it.remove(LAST_SYNC)
        it.remove(LAST_IMPORTED); it.remove(LAST_EXPORTED); it.remove(LAST_CONFLICTS); it.remove(LAST_ERRORS)
        if (uri == null) it[ENABLED] = false
    }

    suspend fun setEnabled(v: Boolean) = store.edit { it[ENABLED] = v }

    suspend fun setTwoWay(on: Boolean) = store.edit { it[TWO_WAY] = on }

    suspend fun recordSync(
        ms: Long,
        status: String,
        aggregates: Map<String, String>,
        imported: Int = 0,
        exported: Int = 0,
        conflicts: Int = 0,
        errors: Int = 0,
    ) = store.edit {
        it[LAST_SYNC] = ms
        it[STATUS] = status
        it[LAST_IMPORTED] = imported
        it[LAST_EXPORTED] = exported
        it[LAST_CONFLICTS] = conflicts
        it[LAST_ERRORS] = errors
        it[AGG] = json.encodeToString(mapSer, aggregates)
    }

    suspend fun setStatus(status: String) = store.edit { it[STATUS] = status }

    private companion object {
        val TREE = stringPreferencesKey("vault_tree_uri")
        val ENABLED = booleanPreferencesKey("vault_enabled")
        val LAST_SYNC = longPreferencesKey("vault_last_sync")
        val STATUS = stringPreferencesKey("vault_status")
        val AGG = stringPreferencesKey("vault_aggregates")
        val TWO_WAY = booleanPreferencesKey("vault_two_way")
        val LAST_IMPORTED = intPreferencesKey("vault_last_imported")
        val LAST_EXPORTED = intPreferencesKey("vault_last_exported")
        val LAST_CONFLICTS = intPreferencesKey("vault_last_conflicts")
        val LAST_ERRORS = intPreferencesKey("vault_last_errors")
    }
}
