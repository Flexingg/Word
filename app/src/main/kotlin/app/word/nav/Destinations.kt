package app.word.nav

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

@Serializable data object Today
@Serializable data object Read
@Serializable data object Listen
@Serializable data object Notes
@Serializable data object Plans
@Serializable data object Settings

/** Top-level bottom-bar destinations. */
enum class TopLevelDestination(
    val route: Any,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    TODAY(Today, "Today", Icons.Outlined.Home, Icons.Filled.Home),
    READ(Read, "Read", Icons.Outlined.AutoStories, Icons.Filled.AutoStories),
    LISTEN(Listen, "Listen", Icons.Outlined.Headphones, Icons.Filled.Headphones),
    NOTES(Notes, "Notes", Icons.Outlined.Edit, Icons.Filled.Edit),
    PLANS(Plans, "Plans", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
}
