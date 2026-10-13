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
import app.word.feature.audio.CarModeScreen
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
import app.word.feature.plans.PlanBuilderScreen
import app.word.feature.plans.PlanDetailScreen
import app.word.feature.plans.PlansScreen
import app.word.feature.progress.ProgressScreen
import app.word.feature.progress.YearInReviewScreen
import androidx.navigation.NavController
import androidx.navigation.toRoute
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
    var carMode by rememberSaveable { mutableStateOf(false) }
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
    fun isRouteOf(kc: kotlin.reflect.KClass<*>) = current?.hierarchy?.any { it.hasRoute(kc) } == true

    // The reader routes belong to the Read tab (bottom bar highlights it).
    val topLevel = TopLevelDestination.entries.firstOrNull { d ->
        isRoute(d.route) || (d == TopLevelDestination.READ && isRouteOf(Reader::class))
    }
    val isSettings = isRoute(Settings)
    // Reader, Search, Lexicon, Progress and the plan screens draw their own top bars.
    val ownsTopBar = topLevel == TopLevelDestination.READ || isRouteOf(Search::class) || isRouteOf(Lexicon::class) ||
        isRouteOf(NoteEditor::class) || isRoute(Progress) || isRoute(YearInReview) || isRouteOf(PlanDetail::class) || isRoute(PlanBuilder)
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
                            onClick = { navController.navigateTopLevel(d.route) },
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
            composable<Today>(
                deepLinks = listOf(navDeepLink<Today>(basePath = "${DEEP_LINK_BASE}today")),
            ) {
                TodayScreen(
                    onContinueReading = { navController.navigateTopLevel(Read) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenProgress = { navController.navigate(Progress) },
                    onOpenPlans = { navController.navigateTopLevel(Plans) },
                    onOpenPlan = { navController.navigate(PlanDetail(it)) },
                )
            }
            composable<Progress>(
                deepLinks = listOf(navDeepLink<Progress>(basePath = "${DEEP_LINK_BASE}progress")),
            ) {
                ProgressScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter -> navController.navigate(Reader(book, chapter)) },
                    onOpenYearInReview = { navController.navigate(YearInReview) },
                )
            }
            composable<YearInReview>(
                deepLinks = listOf(navDeepLink<YearInReview>(basePath = "${DEEP_LINK_BASE}year")),
            ) {
                YearInReviewScreen(onBack = { navController.popBackStack() })
            }
            composable<Continue>(
                deepLinks = listOf(navDeepLink<Continue>(basePath = "${DEEP_LINK_BASE}continue")),
            ) {
                ContinueHandler(
                    onRead = {
                        navController.navigate(Read) { popUpTo<Continue> { inclusive = true } }
                    },
                    onListen = {
                        navController.navigate(Listen) { popUpTo<Continue> { inclusive = true } }
                    },
                )
            }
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
            composable<Plans> {
                PlansScreen(
                    onOpenPlan = { navController.navigate(PlanDetail(it)) },
                    onNewPlan = { navController.navigate(PlanBuilder) },
                )
            }
            composable<PlanDetail> { entry ->
                PlanDetailScreen(
                    planId = entry.toRoute<PlanDetail>().planId,
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter -> navController.navigate(Reader(book, chapter)) },
                )
            }
            composable<PlanBuilder> {
                PlanBuilderScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { id ->
                        navController.navigate(PlanDetail(id)) { popUpTo<PlanBuilder> { inclusive = true } }
                    },
                )
            }
            composable<Settings> { SettingsScreen() }
        }
    }

    AnimatedVisibility(visible = playerExpanded) {
        FullPlayer(
            onCollapse = { playerExpanded = false },
            onCarMode = { carMode = true },
            onReadAlong = { book, chapter ->
                playerExpanded = false
                navController.navigate(Reader(book, chapter))
            },
            sharedScope = this@SharedTransitionLayout,
            visibilityScope = this,
        )
    }
    if (carMode) CarModeScreen(onExit = { carMode = false })
    }
}

/** Switches bottom-bar tabs the usual way: one copy of each tab, state saved and restored. */
private fun NavController.navigateTopLevel(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
