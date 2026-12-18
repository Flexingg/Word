package app.word.feature.memory

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.word.core.model.memory.ProgressiveCloze

internal fun initials(text: String) = ProgressiveCloze.render(text, 4, "practice").joinToString("") { it.hint }

internal data class RecallWord(val expected: String?, val typed: String?) {
    val correct get() = expected != null && expected.equals(typed, true)
}

// Align insertions and omissions, so one missing word does not mark every later word wrong.
internal fun compareRecall(answer: String, input: String): List<RecallWord> {
    val pattern = Regex("""[\p{L}\p{N}]+""")
    fun words(s: String) = pattern.findAll(s).take(500).map { it.value }.toList()
    val a = words(answer)
    val b = words(input)
    val d = Array(a.size + 1) { i -> IntArray(b.size + 1) { j -> i + j } }
    for (i in 1..a.size) for (j in 1..b.size) {
        val cost = if (a[i - 1].equals(b[j - 1], true)) 0 else 1
        d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
    }
    var i = a.size
    var j = b.size
    val result = mutableListOf<RecallWord>()
    while (i + j > 0) {
        result += when {
            i > 0 && d[i][j] == d[i - 1][j] + 1 -> RecallWord(a[--i], null)
            j > 0 && d[i][j] == d[i][j - 1] + 1 -> RecallWord(null, b[--j])
            else -> RecallWord(a[--i], b[--j])
        }
    }
    return result.asReversed()
}

@Composable
internal fun TypedRecall(answer: String) {
    var input by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf(false) }
    OutlinedTextField(input, { input = it; checked = false }, label = { Text("Type or dictate from memory") },
        minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
    TextButton(onClick = { checked = !checked }) { Text(if (checked) "Hide answer" else "Compare") }
    if (checked) {
        val words = remember(answer, input) { compareRecall(answer, input) }
        Text("Word check · first 500 words · ${words.count { it.correct }} of ${words.size} matched")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) { Text("Your words"); Text(input) }
            Column(Modifier.weight(1f)) { Text("Original"); Text(answer) }
        }
        words.filterNot { it.correct }.forEach {
            Text("${it.typed ?: "(missing)"} → ${it.expected ?: "(extra)"}", color = MaterialTheme.colorScheme.error)
        }
    }
}
