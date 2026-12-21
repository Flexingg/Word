package app.word.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import app.word.core.data.ContinueRepository
import app.word.core.data.LastMode
import app.word.core.media.PlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.first
import javax.inject.Inject

@HiltViewModel
class ContinueViewModel @Inject constructor(
    private val continueRepo: ContinueRepository,
    private val playback: PlaybackController,
) : ViewModel() {
    /** Resumes the last-used mode. Returns the mode so the caller can open the matching screen. */
    suspend fun resume(): LastMode {
        val t = continueRepo.target.first()
        if (t.mode == LastMode.LISTEN) playback.playChapter(t.ref, t.positionMs)
        return t.mode
    }
}

/** Target of `word://continue` (widgets, notifications): resume reading or listening where the user left off. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContinueHandler(onRead: () -> Unit, onListen: () -> Unit, viewModel: ContinueViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) {
        if (viewModel.resume() == LastMode.READ) onRead() else onListen()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
}
