@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.model.Labs
import app.word.core.model.VerseId

/** The two reader sheets of the module library. */
sealed interface LibrarySheet {
    /** Every installed commentary's entries for [verse]; for a [wholeChapter], the chapter introduction and first verse range. */
    data class Commentary(val verse: VerseId, val wholeChapter: Boolean = false) : LibrarySheet

    /** [verse] in the BSB and every installed translation. */
    data class Compare(val verse: VerseId) : LibrarySheet
}

/** The verse-menu items "Commentaries" and "Compare translations", for use inside the selection's DropdownMenu. Labs only. */
@Composable
fun ColumnScope.LibraryVerseMenuItems(onSheet: (isCompare: Boolean) -> Unit) {
    if (!Labs.enabled) return
    DropdownMenuItem(
        text = { Text("Commentaries") },
        leadingIcon = { Icon(Icons.Outlined.AutoStories, null) },
        onClick = { onSheet(false) },
    )
    DropdownMenuItem(
        text = { Text("Compare translations") },
        leadingIcon = { Icon(Icons.Outlined.Translate, null) },
        onClick = { onSheet(true) },
    )
}

/** The chapter menu's "Commentary" item. Labs only. */
@Composable
fun ColumnScope.LibraryChapterMenuItem(onClick: () -> Unit) {
    if (!Labs.enabled) return
    DropdownMenuItem(
        text = { Text("Commentary") },
        leadingIcon = { Icon(Icons.Outlined.AutoStories, null) },
        onClick = onClick,
    )
}

/** Shows [sheet] as a bottom sheet; nothing when it is null or Labs is off. */
@Composable
fun LibrarySheetHost(sheet: LibrarySheet?, onDismiss: () -> Unit) {
    if (sheet == null || !Labs.enabled) return
    val viewModel = hiltViewModel<LibrarySheetsViewModel>()
    when (sheet) {
        is LibrarySheet.Commentary -> CommentarySheet(sheet, onDismiss, viewModel)
        is LibrarySheet.Compare -> CompareSheet(sheet, onDismiss, viewModel)
    }
}

@Composable
private fun CommentarySheet(sheet: LibrarySheet.Commentary, onDismiss: () -> Unit, viewModel: LibrarySheetsViewModel) {
    val data by produceState<CommentarySheetData?>(null, sheet) { value = viewModel.commentary(sheet) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val d = data
        SheetBody(title = d?.title.orEmpty()) {
            when {
                d == null -> Unit
                d.items.isEmpty() -> Empty(
                    if (d.hasCommentaries) "The installed commentaries have nothing on this passage."
                    else "No commentaries installed. Add one under Settings, Library (Labs).",
                )
                else -> d.items.forEachIndexed { i, hit ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text(hit.moduleName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary)
                    Text(hit.range, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ModuleText(hit.text, Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun CompareSheet(sheet: LibrarySheet.Compare, onDismiss: () -> Unit, viewModel: LibrarySheetsViewModel) {
    val data by produceState<CompareSheetData?>(null, sheet) { value = viewModel.compare(sheet.verse) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val d = data
        SheetBody(title = d?.title.orEmpty()) {
            if (d != null) {
                d.rows.forEachIndexed { i, row ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    Text(row.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary)
                    ModuleText(
                        row.text,
                        Modifier.padding(top = 4.dp),
                        MaterialTheme.typography.bodyLarge.copy(fontFamily = ScriptureFontFamily),
                    )
                }
                if (d.rows.size <= 1) Empty("No other translations installed. Add one under Settings, Library (Labs).")
            }
        }
    }
}

@Composable
private fun SheetBody(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 12.dp))
        content()
    }
}

@Composable
private fun Empty(message: String) {
    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
}
