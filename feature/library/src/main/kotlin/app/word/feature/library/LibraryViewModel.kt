package app.word.feature.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.modules.BookSection
import app.word.core.modules.ImportException
import app.word.core.modules.ImportState
import app.word.core.modules.ModuleInfo
import app.word.core.modules.ModuleRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ModuleRepository,
) : ViewModel() {
    val modules: StateFlow<List<ModuleInfo>> = repository.modules
    val importState: StateFlow<ImportState> = repository.importState

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    /** Imports the file the user picked. The copy and the import run in the background (see [importState]). */
    fun importModule(uri: Uri) {
        val resolver = context.contentResolver
        val input = runCatching { resolver.openInputStream(uri) }.getOrNull()
        if (input == null) { _messages.tryEmit("Could not open that file."); return }
        if (!repository.startImport(displayName(uri), input)) _messages.tryEmit("An import is already running.")
    }

    fun dismissImportResult() = repository.clearImportState()

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id); _messages.tryEmit("Module removed") }
    }

    fun exportLibrary(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val out = context.contentResolver.openOutputStream(uri) ?: error("Could not write there.")
                out.use { repository.exportLibrary(it) }
            }
            _messages.tryEmit(result.fold({ "Exported $it module${if (it == 1) "" else "s"}" }, { "Export failed: ${it.message}" }))
        }
    }

    fun importLibrary(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: error("Could not open that file.")
                input.use { repository.importLibrary(it) }
            }
            _messages.tryEmit(
                result.fold(
                    { "Restored ${it.size} module${if (it.size == 1) "" else "s"}" },
                    { if (it is ImportException) it.message.orEmpty() else "Restore failed: ${it.message}" },
                ),
            )
        }
    }

    suspend fun tableOfContents(id: String): List<BookSection> = repository.tableOfContents(id)

    suspend fun section(id: String, index: Int): BookSection? = repository.section(id, index)

    fun module(id: String): ModuleInfo? = repository.module(id)

    private fun displayName(uri: Uri): String {
        val fromProvider = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "module"
    }
}
