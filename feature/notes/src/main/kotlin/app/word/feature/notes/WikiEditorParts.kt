package app.word.feature.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.AutoStories
import app.word.core.designsystem.FluidRadius
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.GlassSurface
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluid.TextButton
import app.word.core.markdown.WikiIndex
import app.word.core.modules.ModuleInfo

/** One thing the `[[` or `#` autocomplete can insert. */
internal data class WikiPick(val label: String, val kind: Kind, val insert: String) {
    enum class Kind { NOTE, TOPIC, VERSE, TAG, BOOK }
}

/** Picks for the text typed after `[[`: note titles, existing topics, imported books, and a Bible reference once one parses. */
internal fun linkPicks(
    index: WikiIndex,
    query: String,
    verse: RefCandidate?,
    books: List<ModuleInfo> = emptyList(),
): List<WikiPick> {
    val q = query.trim()
    val bookQuery = if (q.startsWith("book:", ignoreCase = true)) q.substringAfter(':').trim() else q
    val bookPicks = if (books.isEmpty()) emptyList() else {
        books.filter {
            q.startsWith("book:", ignoreCase = true) ||
                (q.isNotEmpty() && (it.name.contains(bookQuery, ignoreCase = true) || it.id.contains(bookQuery, ignoreCase = true)))
        }.take(6).map { b ->
            WikiPick(b.name, WikiPick.Kind.BOOK, "[[book:${b.id}|${b.name}]]")
        }
    }
    return listOfNotNull(verse?.let { WikiPick(it.label, WikiPick.Kind.VERSE, it.wikilink) }) +
        bookPicks +
        index.suggest(query).map {
            WikiPick(
                it.text,
                if (it.kind == WikiIndex.SuggestionKind.NOTE) WikiPick.Kind.NOTE else WikiPick.Kind.TOPIC,
                "[[${it.text}]]",
            )
        }
}

/** Picks for the text typed after `#`: existing tags, most used first. */
internal fun tagPicks(index: WikiIndex, query: String): List<WikiPick> =
    index.suggestTags(query).map { WikiPick("#$it", WikiPick.Kind.TAG, "#$it ") }

/** A floating strip of autocomplete chips above the format bar. */
@Composable
internal fun WikiPickBar(picks: List<WikiPick>, onPick: (WikiPick) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    GlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(FluidRadius.lg),
        level = GlassLevel.Regular,
        elevation = 12.dp,
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (p in picks) {
                Row(
                    Modifier
                        .clickable(onClickLabel = "Insert ${p.label}") { onPick(p) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(p.kind.icon(), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(16.dp))
                    Text(p.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun WikiPick.Kind.icon(): ImageVector = when (this) {
    WikiPick.Kind.NOTE -> Icons.Outlined.Description
    WikiPick.Kind.TOPIC -> Icons.Outlined.Lightbulb
    WikiPick.Kind.VERSE -> Icons.Outlined.MenuBook
    WikiPick.Kind.TAG -> Icons.Outlined.Tag
    WikiPick.Kind.BOOK -> Icons.Outlined.AutoStories
}

/** "N notes link to “Old”: Update N links" shown under the title after a rename. */
@Composable
internal fun RenameBanner(offer: RenameOffer, onUpdate: () -> Unit, onKeep: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = scheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)) {
            Text(
                "${offer.count} ${if (offer.count == 1) "note links" else "notes link"} to “${offer.old}”.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSecondaryContainer,
            )
            Row {
                TextButton(onClick = onUpdate) { Text("Update ${offer.count} ${if (offer.count == 1) "link" else "links"}") }
                TextButton(onClick = onKeep) { Text("Keep as is") }
            }
        }
    }
}

/** "Linked mentions" (and optional "Unlinked mentions" with a one-tap Link) at the bottom of a note. */
@Composable
internal fun LinkedMentions(
    links: NoteLinks,
    onOpenNote: (String) -> Unit,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (links.linked.isEmpty() && links.unlinked.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        if (links.linked.isNotEmpty()) {
            SectionTitle("Linked mentions", links.linked.size)
            links.linked.forEach { n ->
                MentionRow(n.title, n.snippets, onClick = { onOpenNote(n.id) })
            }
        }
        if (links.unlinked.isNotEmpty()) {
            SectionTitle("Unlinked mentions", links.unlinked.size)
            links.unlinked.forEach { n ->
                MentionRow(n.title, listOf(n.snippet), onClick = { onOpenNote(n.id) }) {
                    TextButton(onClick = { onLink(n.id) }) {
                        Icon(Icons.Outlined.Link, null, Modifier.size(16.dp))
                        Text("  Link")
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, count: Int) {
    Text("$text · $count", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun MentionRow(title: String, snippets: List<String>, onClick: () -> Unit, action: @Composable (() -> Unit)? = null) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClick = onClick).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                snippets.forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            action?.invoke()
        }
    }
}
