package app.word.feature.notes

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier

internal fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
