@file:OptIn(ExperimentalLayoutApi::class)

package app.word.feature.prayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import app.word.core.data.Prayer
import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.cornerMotif
import app.word.core.designsystem.fluid.AssistChip
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluidSharedBounds
import app.word.core.designsystem.wordPanel
import app.word.core.model.VerseId
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val MEDIUM_DATE: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

internal fun Long.localDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

internal fun Long.mediumDate(): String = MEDIUM_DATE.format(localDate())

/** Formats a clock time the way the device does (12- or 24-hour). */
@Composable
internal fun rememberTimeFormat(): (LocalTime) -> String {
    val context = LocalContext.current
    return remember(context) {
        val f = if (android.text.format.DateFormat.is24HourFormat(context)) DateTimeFormatter.ofPattern("H:mm")
        else DateTimeFormatter.ofPattern("h:mm a")
        val format: (LocalTime) -> String = { t -> f.format(t) }
        format
    }
}

internal fun PrayerFor.label(): String? = when (this) {
    PrayerFor.Me -> null
    is PrayerFor.Person -> person.name
    is PrayerFor.Group -> group.name
    PrayerFor.Unknown -> null
}

internal fun PrayerFor.icon(): ImageVector = when (this) {
    PrayerFor.Me -> Icons.Outlined.SelfImprovement
    is PrayerFor.Person -> Icons.Outlined.Person
    is PrayerFor.Group -> Icons.Outlined.Groups
    PrayerFor.Unknown -> Icons.Outlined.VolunteerActivism
}

/** Small tinted label: who a prayer is for. */
@Composable
internal fun WhoLabel(who: PrayerFor, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.small, color = scheme.secondaryContainer, modifier = modifier) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(who.icon(), null, Modifier.size(16.dp), tint = scheme.onSecondaryContainer)
            Text(who.label() ?: "My prayer life", style = MaterialTheme.typography.labelMedium, color = scheme.onSecondaryContainer)
        }
    }
}

/**
 * A prayer in a list: who it's for (unless the section already says), the request, linked passages, its answer when
 * answered, and a Prayed button that counts each time the user prays it.
 */
@Composable
internal fun PrayerCard(
    prayer: Prayer,
    who: PrayerFor,
    showWho: Boolean,
    passageLabel: (Int, Int) -> String,
    onClick: () -> Unit,
    onPrayed: () -> Unit,
    onOpenPassage: (book: Int, chapter: Int, verse: Int?) -> Unit,
    modifier: Modifier = Modifier,
    /** Morphs into the editor; pass false for a second copy of the same prayer on screen (keys must be unique). */
    sharedBounds: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val accent = if (prayer.answered) scheme.tertiary else scheme.primary
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = Color.Transparent,
        contentColor = scheme.onSurface,
        modifier = (if (sharedBounds) modifier.fluidSharedBounds("prayer-${prayer.id}") else modifier)
            .fillMaxWidth()
            .wordPanel(accent, featured = false),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showWho || prayer.reminders.any { it.enabled }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showWho) WhoLabel(who)
                    Spacer(Modifier.weight(1f))
                    if (!prayer.answered && prayer.reminders.any { it.enabled }) {
                        Icon(Icons.Outlined.NotificationsActive, "Has a reminder", Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                    }
                }
            }
            Text(prayer.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (prayer.details.isNotBlank()) {
                Text(
                    prayer.details,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (prayer.passages.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    prayer.passages.take(4).forEach { p ->
                        val id = VerseId(p.start)
                        AssistChip(
                            onClick = { onOpenPassage(id.book, id.chapter, id.verse.takeIf { it > 0 }) },
                            label = { Text(passageLabel(p.start, p.end)) },
                            leadingIcon = { Icon(Icons.Outlined.MenuBook, null, Modifier.size(18.dp)) },
                        )
                    }
                }
            }
            if (prayer.answered) {
                AnsweredBox(prayer)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        prayedText(prayer),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        onPrayed()
                    }) {
                        Icon(Icons.Outlined.VolunteerActivism, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Prayed")
                    }
                }
            }
        }
    }
}

internal fun prayedText(p: Prayer): String = when (p.prayedCount) {
    0 -> "Added ${p.created.mediumDate()}"
    1 -> "Prayed once · ${p.lastPrayed?.mediumDate().orEmpty()}"
    else -> "Prayed ${p.prayedCount} times · last ${p.lastPrayed?.mediumDate().orEmpty()}"
}

/** The answer to a prayer: when, and the user's note on how. */
@Composable
internal fun AnsweredBox(prayer: Prayer, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.tertiaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .cornerMotif(scheme.tertiary, BlobShape.SUNNY12, alpha = 0.14f),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.TaskAlt, null, Modifier.size(18.dp), tint = scheme.onTertiaryContainer)
                Text(
                    "Answered" + (prayer.answeredAt?.let { " · ${it.mediumDate()}" } ?: ""),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onTertiaryContainer,
                )
            }
            if (prayer.answerNote.isNotBlank()) {
                Text(prayer.answerNote, style = MaterialTheme.typography.bodyMedium, color = scheme.onTertiaryContainer)
            }
        }
    }
}
