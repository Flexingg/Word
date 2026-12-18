package app.word

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.HabitRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import javax.inject.Inject

private fun Context.gatePrefs() = getSharedPreferences("reading_gate", Context.MODE_PRIVATE)
private fun Context.protectedApps(): Set<String> = buildSet {
    add(packageName)
    add("com.android.settings")
    add("com.android.systemui")
    android.provider.Telephony.Sms.getDefaultSmsPackage(this@protectedApps)?.let { add(it) }
    getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage?.let { add(it) }
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    packageManager.queryIntentActivities(home, 0).forEach { add(it.activityInfo.packageName) }
    Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')?.let { add(it) }
}

internal data class ReadingTotal(val date: LocalDate, val minutes: Int, val chapters: Int) {
    fun needsReading(today: LocalDate, byChapter: Boolean, target: Int): Boolean =
        date == today && (if (byChapter) chapters else minutes) < target
}

private val progress = MutableStateFlow<ReadingTotal?>(null)
private val connected = MutableStateFlow(false)

@AndroidEntryPoint
class ReadingGateService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {
    @Inject lateinit var habits: HabitRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var targets = emptySet<String>()
    private var lastToast = 0L
    private val clockChanges = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { if (connected.value) configure() }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(clockChanges, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        })
    }

    override fun onServiceConnected() {
        connected.value = true
        gatePrefs().registerOnSharedPreferenceChangeListener(this)
        configure()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) = configure()

    private fun configure() {
        val prefs = gatePrefs()
        targets = if (prefs.getBoolean("enabled", false)) prefs.getStringSet("apps", null).orEmpty() - protectedApps() else emptySet()
        val info = serviceInfo ?: return
        serviceInfo = info.apply {
            packageNames = targets.ifEmpty { setOf(packageName) }.toTypedArray()
            eventTypes = if (targets.isEmpty()) 0 else AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        }
        observer?.cancel()
        progress.value = null
        if (targets.isNotEmpty()) observer = scope.launch {
            habits.readingToday.map { ReadingTotal(it.date, it.readMinutes, it.chapters) }
                .retryWhen { _, _ -> progress.value = null; delay(5000); true }
                .collect { progress.value = it }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg !in targets || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val prefs = gatePrefs()
        val chapters = prefs.getBoolean("chapters", false)
        val goal = prefs.getInt("target", 10)
        val total = progress.value ?: return
        if (!total.needsReading(LocalDate.now(), chapters, goal) || pkg in protectedApps()) return
        if (performGlobalAction(GLOBAL_ACTION_HOME)) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastToast > 2000) {
                val unit = if (chapters) "chapters" else "minutes"
                val done = if (chapters) total.chapters else total.minutes
                Toast.makeText(this, "Read in Word first · $done/$goal $unit today", Toast.LENGTH_SHORT).show()
                lastToast = now
            }
        }
    }
    override fun onInterrupt() = Unit
    override fun onDestroy() {
        unregisterReceiver(clockChanges)
        gatePrefs().unregisterOnSharedPreferenceChangeListener(this)
        scope.cancel()
        progress.value = null
        connected.value = false
        super.onDestroy()
    }
}

@Composable
fun ReadingGateSettings() {
    val context = LocalContext.current
    val prefs = remember { context.gatePrefs() }
    var selected by remember { mutableStateOf(prefs.getStringSet("apps", null).orEmpty().toSet()) }
    var byChapter by remember { mutableStateOf(prefs.getBoolean("chapters", false)) }
    var goal by remember { mutableIntStateOf(prefs.getInt("target", 10)) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var editing by remember { mutableStateOf(false) }
    val active by connected.collectAsStateWithLifecycle()
    val today by progress.collectAsStateWithLifecycle()
    val status = when {
        !enabled -> "Off"
        !active -> "Enable Word reading goal in Accessibility"
        else -> today?.let { "${if (byChapter) it.chapters else it.minutes}/$goal ${if (byChapter) "chapters" else "minutes"} · ${selected.size} apps" } ?: "Checking reading progress…"
    }
    OutlinedButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) { Text("Read before apps · $status") }
    if (!editing) return
    var apps by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var query by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf(selected) }
    var chapters by remember { mutableStateOf(byChapter) }
    var amount by remember { mutableStateOf(goal.toString()) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val excluded = context.protectedApps()
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
                .filter { it.packageName !in excluded && it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
                .map { it.packageName to it.loadLabel(pm).toString() }.sortedBy { it.second.lowercase() }
        }
        draft = draft.intersect(apps.orEmpty().map { it.first }.toSet())
    }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text("Read before apps") },
        text = {
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Text("Word uses Accessibility to detect when a selected app opens and return you Home until you finish reading. It checks app identifiers on this phone only. It does not read screen content or share your choices.")
                    Text("Resets at local midnight. Listening doesn’t count. System apps are excluded.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!chapters, { chapters = false }, { Text("Minutes") })
                        FilterChip(chapters, { chapters = true }, { Text("Chapters") })
                    }
                    OutlinedTextField(amount, { amount = it.filter(Char::isDigit).take(3) }, singleLine = true,
                        label = { Text("Daily target (1–999)") }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                    OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Find apps · ${draft.size} selected") })
                    if (apps == null) LinearProgressIndicator()
                    else if (apps.isNullOrEmpty()) Text("No eligible apps found.")
                }
                items(apps.orEmpty().filter { it.second.contains(query, true) }, key = { it.first }) { (id, label) ->
                    Row(Modifier.fillMaxWidth().toggleable(id in draft) { draft = if (it) draft + id else draft - id }.padding(vertical = 12.dp)) {
                        Checkbox(id in draft, null)
                        Text(label, Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (enabled) prefs.edit().putBoolean("enabled", false).apply()
                enabled = false
                editing = false
            }) { Text(if (enabled) "Turn off" else "Cancel") }
        },
        confirmButton = {
            TextButton(enabled = apps != null && draft.isNotEmpty() && (amount.toIntOrNull() ?: 0) > 0, onClick = {
                enabled = true
                selected = draft
                goal = amount.toInt()
                byChapter = chapters
                prefs.edit().putStringSet("apps", selected).putBoolean("chapters", chapters)
                    .putInt("target", goal).putBoolean("enabled", true).apply()
                editing = false
                if (!active) try {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context, "Open Android Settings and look for Accessibility", Toast.LENGTH_LONG).show()
                }
            }) { Text(if (active) "Save" else "Agree & set up") }
        },
    )
}

@Composable
fun ReadingGateSummary(onSettings: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.gatePrefs() }
    val total by progress.collectAsStateWithLifecycle()
    val running by connected.collectAsStateWithLifecycle()
    if (!prefs.getBoolean("enabled", false)) return
    val byChapter = prefs.getBoolean("chapters", false)
    val target = prefs.getInt("target", 10)
    val current = total?.takeIf { it.date == LocalDate.now() }
    val amount = if (byChapter) current?.chapters else current?.minutes
    val unit = if (byChapter) "chapters" else "minutes"
    val message = when {
        !running -> "Read before apps · Finish setup"
        amount == null -> "Checking reading progress…"
        amount >= target -> "Apps unlocked for today · $amount/$target $unit"
        else -> "Read before apps · $amount/$target $unit"
    }
    TextButton(onClick = onSettings) { Text(message) }
}
