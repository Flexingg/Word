@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.modules.BookSection
import kotlinx.coroutines.launch

@Composable
fun ModuleBookScreen(
    moduleId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit = { _, _, _ -> },
    onOpenBook: (moduleId: String, section: Int, block: Int) -> Unit = { _, _, _ -> },
    onOpenNote: (noteId: String) -> Unit = {},
    onNewBookNote: (bookId: String, bookTitle: String, section: Int, startBlock: Int, endBlock: Int, quote: String) -> Unit = { _, _, _, _, _, _ -> },
    circles: @Composable androidx.compose.foundation.layout.BoxScope.(app.word.core.circles.BookReaderBridge) -> Unit = {},
) {
    BookReaderScreen(
        onBack = onBack,
        onOpenReader = onOpenReader,
        onOpenBook = onOpenBook,
        onOpenNote = onOpenNote,
        onNewBookNote = onNewBookNote,
        modifier = modifier,
        circles = circles,
    )
}
