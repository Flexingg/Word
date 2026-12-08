package app.word.feature.circles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.word.core.circles.Activity
import app.word.core.circles.Extras
import app.word.core.circles.VerseLabels
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.TextButton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BookNamesViewModel @Inject constructor(labels: VerseLabels) : ViewModel() {
    val names = MutableStateFlow<Map<Int, String>>(emptyMap())
    init { viewModelScope.launch { names.value = labels.names() } }
}

/** A shared verse (S6) as a card: who shared it, the reference, their comment, and how long ago. */
@Composable
internal fun VerseCard(a: Activity, onOpen: (() -> Unit)?, names: BookNamesViewModel = hiltViewModel()) {
    val book by names.names.collectAsStateWithLifecycle()
    val v = a.verse
    Column(
        Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier).padding(if (onOpen != null) 16.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("${a.name.ifBlank { "Someone" }} shared a verse", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (v != null) Text(Extras.rangeLabel(v.range) { book[it] ?: "Book $it" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        if (v != null && v.comment.isNotBlank()) Text(v.comment, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
        Text(relativeTime(a.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pick one of the built-in plans to start in this circle. */
@Composable
internal fun StartPlanDialog(extras: CircleExtrasViewModel, onDismiss: () -> Unit) {
    val plans by produceState(emptyList<app.word.core.model.plans.Plan>()) { value = runCatching { extras.builtInPlans() }.getOrDefault(emptyList()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start a plan together") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                plans.forEach { p ->
                    Column(Modifier.fillMaxWidth().clickable { onDismiss(); extras.startPlan(p) }.padding(vertical = 10.dp)) {
                        Text(p.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text("${p.totalDays} days", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
