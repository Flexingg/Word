package app.word.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import app.word.core.media.PlaybackEvent
import app.word.feature.audio.FullPlayer
import app.word.feature.audio.MiniPlayer
import app.word.feature.audio.PlayerViewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import app.word.feature.audio.AudioScreen
import app.word.feature.notes.NoteEditorScreen
import app.word.feature.notes.NotesScreen
import app.word.feature.plans.PlansScreen
import app.word.feature.reader.LexiconScreen
import app.word.feature.reader.ReaderScreen
import app.word.feature.search.SearchScreen
import app.word.feature.settings.SettingsScreen
import app.word.feature.today.TodayScreen

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun WordApp(playerViewModel: PlayerViewModel = hiltViewModel(), userEvents: UserEventsViewModel = hiltViewModel()) {
    val navController = rememberNavController()
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    val snackbarHost = remember { SnackbarHostState() }
    LaunchedEffect(playerViewModel) {
        playerViewModel.events.collect { e ->
            when (e) {
                is PlaybackEvent.Message -> snackbarHost.showSnackbar(e.text)
                is PlaybackEvent.NoAudio -> snackbarHost.showSnackbar(e.text)
                PlaybackEvent.RequestNotificationPermission -> {}
            }
        }
    }
    LaunchedEffect(userEvents) {
        userEvents.noteDeleted.collect { deleted ->
            val result = snackbarHost.showSnackbar("Note deleted", actionLabel = "Undo", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) userEvents.restore(deleted)
        }
    }
    BackHandler(enabled = playerExpanded) { playerExpanded = false }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val current = backStackEntry?.destination

    fun isRoute(route: Any) = current?.hierarchy?.any { it.hasRoute(route::class) } == true

    // The reader routes belong to the Read tab (bottom bar highlights it).
    val topLevel = TopLevelDestination.entries.firstOrNull { d ->
        isRoute(d.route) || (d == TopLevelDestination.READ && isRoute(Reader::class))
    }
    val isSettings = isRoute(Settings)
    // Reader, Search and Lexicon draw their own top bars.
    val ownsTopBar = topLevel == TopLevelDestination.READ || isRoute(Search::class) || isRoute(Lexicon::class) ||
        isRoute(NoteEditor::class)
    val showBottomBar = topLevel != null

    SharedTransitionLayout {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            if (!ownsTopBar) {
                TopAppBar(
                    title = { Text(topLevel?.label ?: "Settings") },
                    navigationIcon = {
                        if (isSettings) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (topLevel != null) {
                            IconButton(onClick = { navController.navigate(Settings) }) {
                                Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (showBottomBar) {
              Column {
                // Mini-player sits directly above the bottom bar on top-level screens.
                AnimatedVisibility(visible = !playerExpanded) {
                    MiniPlayer(
                        onExpand = { playerExpanded = true },
                        sharedScope = this@SharedTransitionLayout,
                        visibilityScope = this,
                    )
                }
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
            }
        },
    ) { padding ->
        // Screens with their own top bar handle the status-bar inset themselves.
        val content = if (ownsTopBar) {
            val dir = LocalLayoutDirection.current
            PaddingValues(
                start = padding.calculateStartPadding(dir),
                end = padding.calculateEndPadding(dir),
                bottom = padding.calculateBottomPadding(),
            )
        } else padding
        NavHost(navController, startDestination = Today, modifier = Modifier.padding(content).consumeWindowInsets(content)) {
            composable<Today> { TodayScreen() }
            composable<Read> {
                ReaderScreen(
                    onOpenSearch = { navController.navigate(Search()) },
                    onOpenSettings = { navController.navigate(Settings) },
                    onOpenNote = { navController.navigate(NoteEditor(noteId = it)) },
                    onNewNote = { kind, start, end ->
                        navController.navigate(NoteEditor(kind = kind.id, anchorStart = start, anchorEnd = end))
                    },
                )
            }
            composable<Reader>(
                deepLinks = listOf(navDeepLink<Reader>(basePath = "${DEEP_LINK_BASE}reader")),
            ) {
                ReaderScreen(
                    onOpenSearch = { navController.navigate(Search()) },
                    onOpenSettings = { navController.navigate(Settings) },
                    onOpenNote = { navController.navigate(NoteEditor(noteId = it)) },
                    onNewNote = { kind, start, end ->
                        navController.navigate(NoteEditor(kind = kind.id, anchorStart = start, anchorEnd = end))
                    },
                )
            }
            composable<Lexicon>(
                deepLinks = listOf(navDeepLink<Lexicon>(basePath = "${DEEP_LINK_BASE}lexicon")),
            ) {
                LexiconScreen(
                    onBack = { navController.popBackStack() },
                    onOccurrenceClick = { id -> navController.navigate(Reader(id.book, id.chapter, id.verse)) },
                )
            }
            composable<Search>(
                deepLinks = listOf(navDeepLink<Search>(basePath = "${DEEP_LINK_BASE}search")),
            ) {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onGoToPassage = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenLexicon = { navController.navigate(Lexicon(it)) },
                )
            }
            composable<Listen> { AudioScreen() }
            composable<Notes> {
                NotesScreen(
                    onOpenNote = { navController.navigate(NoteEditor(noteId = it)) },
                    onNewNote = { navController.navigate(NoteEditor(kind = "free")) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            composable<NoteEditor> {
                NoteEditorScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            composable<Plans> { PlansScreen() }
            composable<Settings> { SettingsScreen() }
        }
    }

    AnimatedVisibility(visible = playerExpanded) {
        FullPlayer(
            onCollapse = { playerExpanded = false },
            onReadAlong = { book, chapter ->
                playerExpanded = false
                navController.navigate(Reader(book, chapter))
            },
            sharedScope = this@SharedTransitionLayout,
            visibilityScope = this,
        )
    }
    }
}
