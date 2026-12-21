@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.feature.circles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluidTopAppBarColors

/** A page with the app's glass top bar and a back button; [content] gets the padding to apply as content padding. */
@Composable
internal fun CirclesPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(scroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text(title, maxLines = 1) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                    actions = actions,
                    scrollBehavior = scroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        content = content,
    )
}

/** Profile photos already fetched, so scrolling a list does not download them again. */
private val photoCache = object : android.util.LruCache<String, Bitmap>(24) {}

/**
 * A round avatar: the member's profile photo (their Google photo URL from the member doc, fetched once and cached
 * in memory) or, until it loads or when there is none, their initial.
 */
@Composable
internal fun Initial(name: String, size: Dp = 40.dp, photoUrl: String? = null) {
    var bitmap by remember(photoUrl) { mutableStateOf(photoUrl?.let { photoCache.get(it) }) }
    LaunchedEffect(photoUrl) {
        if (photoUrl == null || bitmap != null || !photoUrl.startsWith("https://")) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(photoUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 8_000; readTimeout = 8_000 }
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.also { photoCache.put(photoUrl, it) }
        }
    }
    Box(
        Modifier.size(size).clip(app.word.core.designsystem.FlowerShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), contentDescription = "$name's photo", Modifier.size(size), contentScale = ContentScale.Crop)
        else Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

private const val MINUTE = 60_000L

/** "just now", "5 min ago", "3 h ago", "yesterday", "4 d ago", else a short date. */
internal fun relativeTime(ms: Long?, nowMs: Long = System.currentTimeMillis()): String {
    if (ms == null) return ""
    val d = nowMs - ms
    return when {
        d < MINUTE -> "just now"
        d < 60 * MINUTE -> "${d / MINUTE} min ago"
        d < 24 * 60 * MINUTE -> "${d / (60 * MINUTE)} h ago"
        d < 2 * 24 * 60 * MINUTE -> "yesterday"
        d < 30L * 24 * 60 * MINUTE -> "${d / (24 * 60 * MINUTE)} d ago"
        else -> java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
    }
}

/** Plain-language progress line for a member: streak and what they read today. */
internal fun progressLine(streak: Int, todayDone: Boolean, label: String): String = buildString {
    if (todayDone) append(if (label.isNotBlank()) "Read $label today" else "Read today") else append("Hasn't read yet today")
    if (streak > 0) append(" · $streak-day streak")
}
