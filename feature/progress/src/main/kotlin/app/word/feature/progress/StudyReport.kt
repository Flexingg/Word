package app.word.feature.progress

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.word.core.data.HabitStats
import app.word.core.data.StudyEvent

@Composable
internal fun StudyReport(stats: HabitStats, names: Map<Int, String>, log: List<StudyEvent>, open: (Int, Int) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("study_goal", Context.MODE_PRIVATE) }
    var target by remember { mutableIntStateOf(prefs.getInt("weekly", 5)) }
    var period by remember { mutableStateOf("7 days") }
    var offset by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    val today = stats.today
    val start = when (period) {
        "Month" -> today.withDayOfMonth(1).minusMonths(offset.toLong())
        "Year" -> today.withDayOfYear(1).minusYears(offset.toLong())
        else -> today.minusDays(6 + offset * 7L)
    }
    val end = when (period) {
        "Month" -> start.plusMonths(1)
        "Year" -> start.plusYears(1)
        else -> start.plusDays(7)
    }
    val events = remember(log, start, end) { log.filter { it.date >= start && it.date < end } }
    val days = remember(stats.daily, start, end) { stats.daily.values.filter { it.date >= start && it.date < end } }
    val read = days.sumOf { it.readSeconds } / 60
    val listen = days.sumOf { it.listenSeconds } / 60
    val active = days.count { it.totalSeconds > 0 || it.chapters > 0 }
    val range = "$start – ${minOf(today, end.minusDays(1))}"
    val summary = "$read min reading · $listen min listening\n$active active days · ${days.sumOf { it.planDays }} plan days\n" +
        "${events.count { it.activity == "NOTE" }} notes · ${events.count { it.activity == "HIGHLIGHT" }} highlights"
    val sessions = remember(events) { events.filter { it.seconds > 0 && it.book in 1..66 && it.chapter > 0 } }
    val books = remember(sessions) { sessions.groupBy { it.book }.mapValues { (_, rows) -> rows.sumOf { it.seconds } }.toList().sortedByDescending { it.second } }
    val frequent = remember(sessions) { sessions.groupingBy { it.book to it.chapter }.eachCount().filterValues { it > 1 }.toList().sortedByDescending { it.second }.take(5) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Study journal", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (label in listOf("7 days", "Month", "Year")) FilterChip(period == label, { period = label; offset = 0 }, { Text(label) })
            }
            Text(range, style = MaterialTheme.typography.labelMedium)
            Text(summary)
            Row {
                TextButton(onClick = { offset++ }) { Text("Previous") }
                TextButton(onClick = { offset-- }, enabled = offset > 0) { Text("Next") }
                TextButton(onClick = {
                    val report = "Word · $range\n$summary\nTime by starting book\n" +
                        books.joinToString("\n") { (id, sec) -> "${names[id] ?: id} · ${sec / 60}m ${sec % 60}s" }
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), "Export summary"))
                }) { Text("Export") }
            }
            if (period == "7 days") {
                Text("Active days · $active of $target" + if (active >= target) " · Goal met" else "")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (n in 1..7) FilterChip(target == n, { target = n; prefs.edit().putInt("weekly", n).apply() }, { Text("$n") })
                }
            }
            OutlinedButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide details" else "Books and timeline") }
            if (expanded) {
                Text("Time by starting book", style = MaterialTheme.typography.titleMedium)
                for ((id, sec) in books) Text("${names[id] ?: id} · ${sec / 60}m ${sec % 60}s")
                if (frequent.isNotEmpty()) Text("Most revisited starting chapters", style = MaterialTheme.typography.titleMedium)
                for ((ref, count) in frequent) {
                    TextButton(onClick = { open(ref.first, ref.second) }) { Text("${names[ref.first]} ${ref.second} · $count visits") }
                }
                Text("Timeline", style = MaterialTheme.typography.titleMedium)
                var page by remember(start) { mutableIntStateOf(0) }
                if (events.isEmpty()) Text("No activity recorded in this period.")
                events.drop(page * 12).take(12).forEach { e ->
                    val label = "${e.date} · ${e.activity.lowercase()}" + if (e.seconds > 0) " · ${e.seconds / 60}m ${e.seconds % 60}s" else ""
                    if (e.book in names && e.chapter > 0) {
                        TextButton(onClick = { open(e.book, e.chapter) }) { Text("$label · ${names[e.book]} ${e.chapter}") }
                    } else Text(label)
                }
                Row {
                    if (page > 0) TextButton(onClick = { page-- }) { Text("Newer") }
                    if ((page + 1) * 12 < events.size) TextButton(onClick = { page++ }) { Text("Older") }
                }
            }
        }
    }
}
