package app.word.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.word.feature.audio.AudioScreen
import app.word.feature.notes.NotesScreen
import app.word.feature.plans.PlansScreen
import app.word.feature.reader.ReaderScreen
import app.word.feature.settings.SettingsScreen
import app.word.feature.today.TodayScreen

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WordApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val current = backStackEntry?.destination

    val topLevel = TopLevelDestination.entries.firstOrNull { d ->
        current?.hierarchy?.any { it.hasRoute(d.route::class) } == true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(topLevel?.label ?: "Settings") },
                actions = {
                    if (topLevel != null) {
                        IconButton(onClick = { navController.navigate(Settings) }) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (topLevel != null) {
                ShortNavigationBar {
                    TopLevelDestination.entries.forEach { d ->
                        val selected = d == topLevel
                        ShortNavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(d.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(if (selected) d.selectedIcon else d.icon, contentDescription = null)
                            },
                            label = { Text(d.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController, startDestination = Today, modifier = Modifier.padding(padding)) {
            composable<Today> { TodayScreen() }
            composable<Read> { ReaderScreen() }
            composable<Listen> { AudioScreen() }
            composable<Notes> { NotesScreen() }
            composable<Plans> { PlansScreen() }
            composable<Settings> { SettingsScreen() }
        }
    }
}
