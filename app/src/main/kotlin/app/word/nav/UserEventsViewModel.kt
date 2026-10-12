package app.word.nav

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.DeletedNote
import app.word.core.data.UserRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** App-wide user-data events: lets any screen delete a note and have the shell offer Undo. */
@HiltViewModel
class UserEventsViewModel @Inject constructor(private val users: UserRepository) : ViewModel() {
    val noteDeleted: SharedFlow<DeletedNote> = users.noteDeleted
    fun restore(note: DeletedNote) { viewModelScope.launch { users.restoreNote(note) } }
}
