package app.word.core.data.cloud

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.word.core.data.HabitStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The user's choices about cloud sync and backup. Kept with the other settings, so they are part of backups too. */
@Singleton
class CloudSettingsRepository @Inject constructor(@HabitStore private val store: DataStore<Preferences>) {
    /** Keep notes in step with the cloud while signed in. On by default: signing in is the choice. */
    val syncEnabled: Flow<Boolean> = store.data.map { it[SYNC] ?: true }

    /** Back everything up about once a day while signed in. */
    val autoBackup: Flow<Boolean> = store.data.map { it[AUTO_BACKUP] ?: true }

    /** When this device last uploaded a backup, so "about once a day" does not need the cloud to be asked. */
    val lastBackupAt: Flow<Long> = store.data.map { it[LAST_BACKUP] ?: 0L }

    suspend fun setSyncEnabled(on: Boolean) = store.edit { it[SYNC] = on }
    suspend fun setAutoBackup(on: Boolean) = store.edit { it[AUTO_BACKUP] = on }
    suspend fun setLastBackupAt(ms: Long) = store.edit { it[LAST_BACKUP] = ms }
    suspend fun lastBackup(): Long = lastBackupAt.first()

    private companion object {
        val SYNC = booleanPreferencesKey("cloud_sync_enabled")
        val AUTO_BACKUP = booleanPreferencesKey("cloud_auto_backup")
        val LAST_BACKUP = longPreferencesKey("cloud_last_backup_at")
    }
}
