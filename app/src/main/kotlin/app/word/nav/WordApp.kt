package app.word.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import app.word.core.media.PlaybackEvent
import app.word.feature.audio.CarModeScreen
import app.word.feature.audio.FlagQueueScreen
import app.word.feature.plans.ShareImportScreen
import app.word.core.model.NoteKind
import app.word.feature.audio.FullPlayer
import app.word.feature.audio.MiniPlayer
import app.word.feature.audio.PlayerViewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import app.word.core.designsystem.FluidPage
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.LocalHazeState
import app.word.core.designsystem.LocalSharedTransitionScope
import app.word.core.designsystem.LocalTopChromePadding
import app.word.core.designsystem.fluidGlass
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.navigation.NavDeepLink
import androidx.navigation.NavGraphBuilder
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.rememberHazeState
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.word.core.designsystem.FluidNavIsland
import app.word.core.designsystem.FluidNavItem
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.IslandHeight
import app.word.core.designsystem.LocalBottomChromePadding
import app.word.core.designsystem.WordTheme
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.designsystem.glassColors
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
import app.word.feature.notes.WikiScreen
import app.word.feature.prayer.PersonScreen
import app.word.feature.memory.CatechismDetailScreen
import app.word.feature.memory.CatechismListScreen
import app.word.feature.memory.CatechismReciteScreen
import app.word.feature.memory.MemoryDeckScreen
import app.word.feature.memory.MemoryReviewScreen
import app.word.feature.prayer.PrayerEditorScreen
import app.word.feature.prayer.PrayerScreen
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.feature.circles.CatechismPublishScreen
import app.word.feature.circles.CircleHomeScreen
import app.word.feature.circles.CircleNoteScreen
import app.word.feature.circles.CirclePlanScreen
import app.word.feature.circles.CircleStudyScreen
import app.word.feature.circles.CirclesBookReaderOverlay
import app.word.feature.circles.CirclesReaderMenu
import app.word.feature.circles.CirclesReaderOverlay
import app.word.feature.reader.ReaderCircles
import app.word.feature.circles.CircleJoinScreen
import app.word.feature.circles.CirclePrayerScreen
import app.word.feature.circles.CircleSettingsScreen
import app.word.feature.circles.CirclesAvailabilityViewModel
import app.word.feature.circles.CirclesScreen
import app.word.feature.circles.CirclesTodayCard
import app.word.feature.donkey.WordDonkeySettingsRoute
import app.word.feature.donkey.WordDonkeySheetHost
import app.word.feature.donkey.WordDonkeyViewModel
import app.word.feature.library.LibraryScreen
import app.word.feature.library.ModuleBookScreen
import app.word.feature.settings.SettingsScreen
import app.word.feature.today.TodayScreen

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun WordApp(
    playerViewModel: PlayerViewModel = hiltViewModel(),
    userEvents: UserEventsViewModel = hiltViewModel(),
    donkeyViewModel: WordDonkeyViewModel = hiltViewModel(),
    circlesAvailability: CirclesAvailabilityViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    val circlesAvailable = circlesAvailability.available
    val readerCircles = remember(circlesAvailable) {
        if (circlesAvailable) ReaderCircles(
            menu = { bridge, range, dismiss -> CirclesReaderMenu(bridge, range, dismiss) },
            overlay = { bridge -> CirclesReaderOverlay(bridge) },
        ) else null
    }
    val bookReaderCircles: (@Composable androidx.compose.foundation.layout.BoxScope.(app.word.core.circles.BookReaderBridge) -> Unit) =
        remember(circlesAvailable) {
            if (circlesAvailable) {
                { bridge ->
                    CirclesBookReaderOverlay(
                        bridge = bridge,
                        onOpenCircleNote = { cid, nid -> navController.navigate(CircleNoteRoute(cid, nid)) },
                    )
                }
            } else {
                {}
            }
        }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val navPrefs = remember { appContext.getSharedPreferences("navigation", 0) }
    var tabs by remember { mutableStateOf(readTabs(navPrefs)) }
    var quick by remember { mutableStateOf<TopLevelDestination?>(null) }
    var downloadsRequested by rememberSaveable { mutableStateOf(false) }
    fun downloads() {
        downloadsRequested = true
        navController.navigateTopLevel(Listen)
    }
    quick?.let { source ->
        QuickActions(source, tabs, { quick = null }, { navController.navigateTopLevel(it.route) },
            { navController.navigate(it) }, ::downloads)
    }
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    var carMode by rememberSaveable { mutableStateOf(false) }
    val donkeySettings by donkeyViewModel.settings.collectAsStateWithLifecycle()
    var donkeySheetOpen by remember { mutableStateOf(false) }
    var donkeyInitialQuery by remember { mutableStateOf("") }
    var donkeyContextHint by remember { mutableStateOf<String?>(null) }
    var donkeyAutoSubmit by remember { mutableStateOf(false) }
    fun openDonkey(query: String = "", contextHint: String? = null, autoSubmit: Boolean = false) {
        donkeyInitialQuery = query
        donkeyContextHint = contextHint
        donkeyAutoSubmit = autoSubmit
        donkeySheetOpen = true
    }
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
        isRouteOf(NoteEditor::class) || isRoute(Progress) || isRoute(YearInReview) || isRouteOf(PlanDetail::class) || isRoute(PlanBuilder) ||
        isRoute(FlagQueue) || isRouteOf(ShareImport::class) || isRoute(MemoryReview) || isRoute(MemoryDeck) ||
        isRoute(Catechisms) || isRouteOf(CatechismDetail::class) || isRouteOf(CatechismRecite::class) || isRouteOf(CatechismReview::class) || isRouteOf(CatechismPublish::class) ||
        isRouteOf(PrayerEditor::class) || isRouteOf(PrayerLink::class) || isRouteOf(PrayerPerson::class) || isRouteOf(Wiki::class) ||
        isRoute(Library) || isRouteOf(ModuleBook::class) || isRoute(BookAudioSettings) || isRoute(DonkeySettings) ||
        isRoute(Circles) || isRouteOf(CircleHome::class) || isRouteOf(CircleSettings::class) || isRouteOf(CirclePrayerDetail::class) || isRouteOf(CircleJoin::class) ||
        isRouteOf(CircleNoteRoute::class) || isRouteOf(CircleStudyRoute::class) || isRouteOf(CirclePlanRoute::class)
    val showBottomBar = topLevel != null
    val reduceMotion = WordTheme.fluid.reduceMotion
    val density = LocalDensity.current

    // The island shrinks while content scrolls down and returns on the way back up (or on a tab change).
    var chromeCompact by remember { mutableStateOf(false) }
    LaunchedEffect(topLevel) { chromeCompact = false }
    val collapseOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y < -6f) chromeCompact = true else if (consumed.y > 6f) chromeCompact = false
                return Offset.Zero
            }
        }
    }
    // Content runs under the floating chrome; screens pad their scroll ends by this much.
    var miniPlayerHeightPx by remember { mutableIntStateOf(0) }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val chromePadding = if (showBottomBar) {
        IslandHeight + ISLAND_GAP * 2 + navBarBottom + with(density) { miniPlayerHeightPx.toDp() }
    } else 0.dp

    // Fresh per destination, so one screen's scroll position never leaves the next one's bar collapsed or frosted.
    val topBarState = remember(current?.route) { TopAppBarState(-Float.MAX_VALUE, 0f, 0f) }
    val topBarScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    val haze = rememberHazeState()
    // Today's large title is a greeting, with the date beneath it.
    val isToday = topLevel == TopLevelDestination.TODAY
    val greeting = remember(isToday) { greetingFor(LocalTime.now()) }
    val date = remember(isToday) { LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault())) }

    SharedTransitionLayout {
    CompositionLocalProvider(LocalSharedTransitionScope provides this) {
    Box(Modifier.fillMaxSize()) {
    FluidScaffold(
        // Only while the shell's own bar is composed: with no bar to set its height limit, this behavior swallows
        // every scroll-down gesture before the screen's list sees it (screens with their own bar, like the note
        // editor and the reader, could not scroll down).
        modifier = if (ownsTopBar) Modifier else Modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        hazeState = haze,
        snackbarHost = {
            SnackbarHost(snackbarHost, Modifier.padding(bottom = if (showBottomBar) chromePadding - navBarBottom else 0.dp))
        },
        topBar = {
            if (!ownsTopBar) {
                FluidTopBar(topBarScroll) {
                    LargeFlexibleTopAppBar(
                        title = { Text(if (isToday) greeting else topLevel?.label ?: "Settings") },
                        subtitle = if (isToday) {
                            { Text(date, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else null,
                        navigationIcon = {
                            if (isSettings) {
                                IconButton(onClick = { navController.popBackStack() }, colors = glassIconButtonColors()) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                                }
                            }
                        },
                        actions = {
                            if (topLevel != null) {
                                app.word.core.designsystem.fluid.FilledTonalButton(
                                    onClick = { quick = topLevel },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                ) { Text("Quick") }
                                IconButton(onClick = { navController.navigate(Settings) }, colors = glassIconButtonColors()) {
                                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                                }
                            }
                        },
                        colors = fluidTopAppBarColors(),
                        scrollBehavior = topBarScroll,
                    )
                }
            }
        },
    ) { padding ->
        // Content runs beneath both the top bar and the floating chrome: the bars report their size through
        // LocalTopChromePadding / LocalBottomChromePadding and each screen pads its scroll ends instead.
        val dir = LocalLayoutDirection.current
        val content = PaddingValues(
            start = padding.calculateStartPadding(dir),
            end = padding.calculateEndPadding(dir),
            bottom = if (showBottomBar) 0.dp else padding.calculateBottomPadding(),
        )
        CompositionLocalProvider(
            LocalBottomChromePadding provides chromePadding,
            LocalTopChromePadding provides if (ownsTopBar) 0.dp else padding.calculateTopPadding(),
        ) {
        NavHost(
            navController,
            startDestination = Today,
            modifier = Modifier.padding(content).consumeWindowInsets(content).nestedScroll(collapseOnScroll),
            enterTransition = { if (reduceMotion) fadeIn(tween(150)) else fluidEnter() },
            exitTransition = { if (reduceMotion) fadeOut(tween(150)) else fluidExit() },
            popEnterTransition = { if (reduceMotion) fadeIn(tween(150)) else fluidPopEnter() },
            popExitTransition = { if (reduceMotion) fadeOut(tween(150)) else fluidPopExit() },
        ) {
            fluidComposable<Today>(
                deepLinks = listOf(navDeepLink<Today>(basePath = "${DEEP_LINK_BASE}today")),
            ) {
                TodayScreen(
                    readingGoal = { app.word.ReadingGateSummary { navController.navigate(Settings) } },
                    onContinueReading = { navController.navigateTopLevel(Read) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenProgress = { navController.navigate(Progress) },
                    onOpenPlans = { navController.navigateTopLevel(Plans) },
                    onOpenPlan = { navController.navigate(PlanDetail(it)) },
                    onOpenMemory = { navController.navigate(MemoryReview) },
                    onDayNote = { iso -> navController.navigate(NoteEditor(kind = NoteKind.DAY.id, day = iso)) },
                    onPlanNote = { planId, name, day, iso ->
                        navController.navigate(
                            NoteEditor(kind = NoteKind.PLAN.id, planId = planId, planDay = day, day = iso, title = "$name - Day $day"),
                        )
                    },
                    onOpenSearch = { navController.navigate(Search()) },
                    onAskDonkey = if (donkeySettings.enabled) { { openDonkey() } } else null,
                    circlesCard = if (circlesAvailable) {
                        { CirclesTodayCard(onOpenCircles = { navController.navigate(Circles) }, onOpenCircle = { navController.navigate(CircleHome(it)) }) }
                    } else null,
                )
            }
            fluidComposable<Progress>(
                deepLinks = listOf(navDeepLink<Progress>(basePath = "${DEEP_LINK_BASE}progress")),
            ) {
                ProgressScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter -> navController.navigate(Reader(book, chapter)) },
                    onOpenYearInReview = { navController.navigate(YearInReview) },
                )
            }
            fluidComposable<YearInReview>(
                deepLinks = listOf(navDeepLink<YearInReview>(basePath = "${DEEP_LINK_BASE}year")),
            ) {
                YearInReviewScreen(onBack = { navController.popBackStack() })
            }
            fluidComposable<Continue>(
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
            fluidComposable<Read> {
                ReaderScreen(
                    onOpenSearch = { navController.navigate(Search()) },
                    onOpenSettings = { navController.navigate(Settings) },
                    onOpenNote = { navController.navigate(NoteEditor(noteId = it)) },
                    onNewNote = { kind, start, end ->
                        navController.navigate(NoteEditor(kind = kind.id, anchorStart = start, anchorEnd = end))
                    },
                    onAskDonkey = if (donkeySettings.enabled) { ctx -> openDonkey(contextHint = ctx) } else null,
                    circles = readerCircles,
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                    onOpenLibrary = { navController.navigate(Library) },
                )
            }
            fluidComposable<Reader>(
                deepLinks = listOf(navDeepLink<Reader>(basePath = "${DEEP_LINK_BASE}reader")),
            ) {
                ReaderScreen(
                    onOpenSearch = { navController.navigate(Search()) },
                    onOpenSettings = { navController.navigate(Settings) },
                    onOpenNote = { navController.navigate(NoteEditor(noteId = it)) },
                    onNewNote = { kind, start, end ->
                        navController.navigate(NoteEditor(kind = kind.id, anchorStart = start, anchorEnd = end))
                    },
                    onAskDonkey = if (donkeySettings.enabled) { ctx -> openDonkey(contextHint = ctx) } else null,
                    circles = readerCircles,
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                    onOpenLibrary = { navController.navigate(Library) },
                )
            }
            fluidComposable<Lexicon>(
                deepLinks = listOf(navDeepLink<Lexicon>(basePath = "${DEEP_LINK_BASE}lexicon")),
            ) {
                LexiconScreen(
                    onBack = { navController.popBackStack() },
                    onOccurrenceClick = { id -> navController.navigate(Reader(id.book, id.chapter, id.verse)) },
                )
            }
            fluidComposable<Search>(
                deepLinks = listOf(navDeepLink<Search>(basePath = "${DEEP_LINK_BASE}search")),
            ) {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onGoToPassage = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenLexicon = { navController.navigate(Lexicon(it)) },
                    onOpenNote = { id -> navController.navigate(NoteEditor(noteId = id)) },
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                    onAskDonkey = if (donkeySettings.enabled) { q -> openDonkey(query = q, autoSubmit = q.isNotBlank()) } else null,
                )
            }
            fluidComposable<Listen> { AudioScreen(onOpenQueue = { navController.navigate(FlagQueue) },
                openDownloads = downloadsRequested, onDownloadsOpened = { downloadsRequested = false }) }
            fluidComposable<FlagQueue>(
                deepLinks = listOf(navDeepLink<FlagQueue>(basePath = "${DEEP_LINK_BASE}flagged")),
            ) {
                FlagQueueScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onWriteNote = { id -> navController.navigate(NoteEditor(kind = "verse", anchorStart = id, anchorEnd = id)) },
                )
            }
            fluidComposable<Notes> {
                NotesScreen(
                    onOpenNote = { navController.navigate(NoteEditor(noteId = it)) },
                    onNewNote = { navController.navigate(NoteEditor(kind = "free")) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenWiki = { page, arg -> navController.navigate(Wiki(page, arg)) },
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                )
            }
            fluidComposable<NoteEditor> { entry ->
                NoteEditorScreen(
                    sharedKey = entry.toRoute<NoteEditor>().noteId?.let { "note-$it" },
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenNote = { navController.navigate(NoteEditor(noteId = it)) },
                    onOpenWiki = { page, arg -> navController.navigate(Wiki(page, arg)) },
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                )
            }
            fluidComposable<Wiki> {
                WikiScreen(
                    onBack = { navController.popBackStack() },
                    onOpenNote = { navController.navigate(NoteEditor(noteId = it)) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenWiki = { page, arg -> navController.navigate(Wiki(page, arg)) },
                    onNewNote = { title -> navController.navigate(NoteEditor(kind = "free", title = title)) },
                )
            }
            fluidComposable<Prayer>(
                deepLinks = listOf(navDeepLink<Prayer>(basePath = "${DEEP_LINK_BASE}prayer")),
            ) {
                PrayerScreen(
                    onOpenPrayer = { navController.navigate(PrayerEditor(prayerId = it)) },
                    onNewPrayer = { personId, groupId -> navController.navigate(PrayerEditor(personId = personId, groupId = groupId)) },
                    onOpenPerson = { navController.navigate(PrayerPerson(it)) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            fluidComposable<PrayerEditor> {
                PrayerEditorScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            fluidComposable<PrayerLink>(
                deepLinks = listOf(navDeepLink<PrayerLink>(basePath = "${DEEP_LINK_BASE}prayer")),
            ) {
                PrayerEditorScreen(
                    onBack = {
                        // Opened from a notification: Back goes to the prayer list rather than out of the app.
                        if (!navController.popBackStack()) navController.navigateTopLevel(Prayer)
                    },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            fluidComposable<PrayerPerson> {
                PersonScreen(
                    onBack = { navController.popBackStack() },
                    onOpenPrayer = { navController.navigate(PrayerEditor(prayerId = it)) },
                    onNewPrayer = { navController.navigate(PrayerEditor(personId = it)) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            fluidComposable<Plans> {
                PlansScreen(
                    onOpenPlan = { navController.navigate(PlanDetail(it)) },
                    onNewPlan = { navController.navigate(PlanBuilder) },
                    onJoinWithCode = { code -> navController.navigate(ShareImport(code)) },
                )
            }
            fluidComposable<ShareImport>(
                deepLinks = listOf(navDeepLink<ShareImport>(basePath = "${DEEP_LINK_BASE}join")),
            ) {
                ShareImportScreen(
                    onBack = { navController.popBackStack() },
                    onDone = { planId ->
                        if (planId != null) navController.navigate(PlanDetail(planId)) { popUpTo<ShareImport> { inclusive = true } }
                        else navController.popBackStack()
                    },
                )
            }
            fluidComposable<PlanDetail> { entry ->
                PlanDetailScreen(
                    planId = entry.toRoute<PlanDetail>().planId,
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter -> navController.navigate(Reader(book, chapter)) },
                    onOpenPlanNote = { planId, name, day, iso ->
                        navController.navigate(
                            NoteEditor(kind = NoteKind.PLAN.id, planId = planId, planDay = day, day = iso, title = "$name - Day $day"),
                        )
                    },
                )
            }
            fluidComposable<PlanBuilder> {
                PlanBuilderScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { id ->
                        navController.navigate(PlanDetail(id)) { popUpTo<PlanBuilder> { inclusive = true } }
                    },
                )
            }
            fluidComposable<Settings>(
                deepLinks = listOf(navDeepLink<Settings>(basePath = "${DEEP_LINK_BASE}settings")),
            ) { SettingsScreen(
                extras = {
                    app.word.ReadingGateSettings()
                    NavigationSettings(tabs, onSave = { next ->
                        tabs = next
                        navPrefs.edit().putString("tabs", next.joinToString(",") { it.name }).apply()
                    }, onAudio = ::downloads, onLibrary = { navController.navigate(Library) })
                },
                onOpenMemory = { navController.navigate(MemoryDeck) },
                onOpenCatechisms = { navController.navigate(Catechisms) },
                onOpenLibrary = { navController.navigate(Library) },
                onOpenDonkey = { navController.navigate(DonkeySettings) },
                onOpenCircles = if (circlesAvailable) { { navController.navigate(Circles) } } else null,
                onOpenBookAudio = { navController.navigate(BookAudioSettings) },
            ) }
            fluidComposable<Circles>(
                deepLinks = listOf(navDeepLink<Circles>(basePath = "${DEEP_LINK_BASE}circles")),
            ) {
                CirclesScreen(
                    onBack = { if (!navController.popBackStack()) navController.navigateTopLevel(Today) },
                    onOpenCircle = { navController.navigate(CircleHome(it)) },
                )
            }
            fluidComposable<CircleHome>(
                deepLinks = listOf(navDeepLink<CircleHome>(basePath = "${DEEP_LINK_BASE}circle")),
            ) {
                CircleHomeScreen(
                    onBack = { if (!navController.popBackStack()) navController.navigate(Circles) },
                    onOpenSettings = { navController.navigate(CircleSettings(it)) },
                    onOpenPrayer = { cid, pid -> navController.navigate(CirclePrayerDetail(cid, pid)) },
                    onOpenNote = { cid, nid -> navController.navigate(CircleNoteRoute(cid, nid)) },
                    onOpenStudy = { cid, sid -> navController.navigate(CircleStudyRoute(cid, sid)) },
                    onOpenPlan = { cid, planId -> navController.navigate(CirclePlanRoute(cid, planId)) },
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                    onOpenCatechism = { navController.navigate(CatechismDetail(it)) },
                )
            }
            fluidComposable<CircleNoteRoute>(
                deepLinks = listOf(navDeepLink<CircleNoteRoute>(basePath = "${DEEP_LINK_BASE}circle-note")),
            ) {
                CircleNoteScreen(
                    onBack = { if (!navController.popBackStack()) navController.navigate(Circles) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                )
            }
            fluidComposable<CircleStudyRoute>(
                deepLinks = listOf(navDeepLink<CircleStudyRoute>(basePath = "${DEEP_LINK_BASE}circle-study")),
            ) {
                CircleStudyScreen(
                    onBack = { if (!navController.popBackStack()) navController.navigate(Circles) },
                    onOpenNote = { cid, nid -> navController.navigate(CircleNoteRoute(cid, nid)) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                )
            }
            fluidComposable<CirclePlanRoute> {
                CirclePlanScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            fluidComposable<CircleSettings> {
                CircleSettingsScreen(
                    onBack = { navController.popBackStack() },
                    onLeft = { if (!navController.popBackStack<Circles>(inclusive = false)) navController.navigate(Circles) { popUpTo<Today>() } },
                )
            }
            fluidComposable<CirclePrayerDetail>(
                deepLinks = listOf(navDeepLink<CirclePrayerDetail>(basePath = "${DEEP_LINK_BASE}circle-prayer")),
            ) { CirclePrayerScreen(onBack = { if (!navController.popBackStack()) navController.navigate(Circles) }) }
            fluidComposable<CircleJoin>(
                deepLinks = listOf(navDeepLink<CircleJoin>(basePath = INVITE_LINK_BASE)),
            ) {
                CircleJoinScreen(
                    onBack = { if (!navController.popBackStack()) navController.navigateTopLevel(Today) },
                    onOpenCircle = { cid -> navController.navigate(CircleHome(cid)) { popUpTo<CircleJoin> { inclusive = true } } },
                )
            }
            fluidComposable<DonkeySettings>(
                deepLinks = listOf(navDeepLink<DonkeySettings>(basePath = "${DEEP_LINK_BASE}donkey/settings")),
            ) {
                WordDonkeySettingsRoute(
                    onBack = { navController.popBackStack() },
                    viewModel = donkeyViewModel,
                )
            }
            fluidComposable<DonkeyAsk>(
                deepLinks = listOf(navDeepLink<DonkeyAsk>(basePath = "${DEEP_LINK_BASE}ask")),
            ) { entry ->
                val q = entry.toRoute<DonkeyAsk>().q.orEmpty()
                LaunchedEffect(q) {
                    openDonkey(query = q, autoSubmit = q.isNotBlank())
                    navController.popBackStack()
                }
            }
            fluidComposable<MemoryReview>(
                deepLinks = listOf(navDeepLink<MemoryReview>(basePath = "${DEEP_LINK_BASE}memory")),
            ) {
                MemoryReviewScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDeck = { navController.navigate(MemoryDeck) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            fluidComposable<MemoryDeck>(
                deepLinks = listOf(navDeepLink<MemoryDeck>(basePath = "${DEEP_LINK_BASE}memory/deck")),
            ) {
                MemoryDeckScreen(
                    onBack = { navController.popBackStack() },
                    onReview = { navController.navigate(MemoryReview) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenCatechisms = { navController.navigate(Catechisms) },
                    onOpenCatechism = { navController.navigate(CatechismDetail(it)) },
                    onReviewCatechism = { navController.navigate(CatechismReview(it)) },
                )
            }
            fluidComposable<Catechisms>(
                deepLinks = listOf(navDeepLink<Catechisms>(basePath = "${DEEP_LINK_BASE}catechisms")),
            ) {
                CatechismListScreen(
                    onBack = { navController.popBackStack() },
                    onOpen = { navController.navigate(CatechismDetail(it)) },
                )
            }
            fluidComposable<CatechismDetail>(
                deepLinks = listOf(navDeepLink<CatechismDetail>(basePath = "${DEEP_LINK_BASE}catechism")),
            ) {
                CatechismDetailScreen(
                    onBack = { navController.popBackStack() },
                    onReview = { navController.navigate(CatechismReview(it)) },
                    onRecite = { navController.navigate(CatechismRecite(it)) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onShareToCircle = if (circlesAvailable) { { navController.navigate(CatechismPublish(it)) } } else null,
                    onSetQuestionOfWeek = if (circlesAvailable) { { id, item -> navController.navigate(CatechismPublish(id, item)) } } else null,
                )
            }
            fluidComposable<CatechismRecite> {
                CatechismReciteScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            fluidComposable<CatechismReview> {
                MemoryReviewScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDeck = { navController.navigate(MemoryDeck) },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                )
            }
            fluidComposable<CatechismPublish> {
                CatechismPublishScreen(onBack = { navController.popBackStack() })
            }
            fluidComposable<Library> {
                LibraryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenBook = { navController.navigate(ModuleBook(it)) },
                )
            }
            fluidComposable<ModuleBook> {
                app.word.feature.library.BookReaderScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { book, chapter, verse -> navController.navigate(Reader(book, chapter, verse)) },
                    onOpenBook = { id, sec, blk -> navController.navigate(ModuleBook(id, sec, blk)) },
                    onOpenNote = { id -> navController.navigate(NoteEditor(noteId = id)) },
                    onNewBookNote = { bookId, bookTitle, sec, startBlk, endBlk, quote ->
                        navController.navigate(
                            NoteEditor(
                                kind = NoteKind.BOOK.id,
                                bookId = bookId,
                                bookTitle = bookTitle,
                                bookSection = sec,
                                bookStart = startBlk,
                                bookEnd = endBlk,
                                bookQuote = quote,
                            ),
                        )
                    },
                    onOpenAudioSettings = { navController.navigate(BookAudioSettings) },
                    circles = bookReaderCircles,
                )
            }
            fluidComposable<BookAudioSettings> {
                app.word.feature.library.BookAudioSettingsScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }
        }
    }

    // Floating chrome over the page: a band of blur that ramps up toward the bottom edge, then the glass
    // mini-player capsule and nav island, all frosting the page beneath them.
    CompositionLocalProvider(LocalHazeState provides haze) {
    AnimatedVisibility(
        visible = showBottomBar,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(FluidSpring.morph()) { it } + fadeIn(FluidSpring.gentle()),
        exit = slideOutVertically(FluidSpring.morph()) { it } + fadeOut(FluidSpring.calm()),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.matchParentSize().fluidGlass(
                    RectangleShape,
                    GlassLevel.Thin,
                    progressive = HazeProgressive.verticalGradient(startIntensity = 0f, endIntensity = 1f),
                    mask = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black),
                    contour = false,
                ),
            )
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = ISLAND_GAP)) {
                AnimatedVisibility(
                    visible = !playerExpanded,
                    // Measured here, not on the player, so the height drops to 0 when there is nothing to play.
                    modifier = Modifier.onSizeChanged { miniPlayerHeightPx = it.height },
                    enter = fadeIn(FluidSpring.gentle()),
                    exit = fadeOut(FluidSpring.calm()),
                ) {
                    MiniPlayer(
                        onExpand = { playerExpanded = true },
                        sharedScope = this@SharedTransitionLayout,
                        visibilityScope = this,
                    )
                }
                FluidNavIsland(
                    items = tabs.map { NAV_ITEMS[it.ordinal] },
                    selectedIndex = tabs.indexOfFirst { it == topLevel },
                    onSelect = { navController.navigateTopLevel(tabs[it].route) },
                    onHold = { quick = tabs[it] },
                    compact = chromeCompact,
                    modifier = Modifier.padding(top = ISLAND_GAP),
                )
            }
        }
    }
    }
    }

    AnimatedVisibility(visible = playerExpanded, enter = fadeIn(FluidSpring.gentle()), exit = fadeOut(FluidSpring.calm())) {
        FullPlayer(
            onCollapse = { playerExpanded = false },
            onCarMode = { carMode = true },
            onOpenQueue = {
                playerExpanded = false
                navController.navigate(FlagQueue)
            },
            onReadAlong = { book, chapter ->
                playerExpanded = false
                navController.navigate(Reader(book, chapter))
            },
            sharedScope = this@SharedTransitionLayout,
            visibilityScope = this,
        )
    }
    if (carMode) CarModeScreen(onExit = { carMode = false })
    if (donkeySheetOpen) {
        WordDonkeySheetHost(
            initialQuery = donkeyInitialQuery,
            contextHint = donkeyContextHint,
            autoSubmit = donkeyAutoSubmit,
            onOpenDeepLink = { link ->
                donkeySheetOpen = false
                val uri = runCatching { android.net.Uri.parse(link) }.getOrNull()
                when (uri?.host) {
                    "reader" -> {
                        val segs = uri.pathSegments
                        val b = segs.getOrNull(0)?.toIntOrNull()
                        val c = segs.getOrNull(1)?.toIntOrNull()
                        val v = uri.getQueryParameter("verse")?.toIntOrNull()
                        if (b != null && c != null) navController.navigate(Reader(b, c, v))
                    }
                    "lexicon" -> {
                        val code = uri.pathSegments.firstOrNull()
                        if (!code.isNullOrBlank()) navController.navigate(Lexicon(code))
                    }
                    "note" -> {
                        val id = uri.pathSegments.firstOrNull()
                        if (!id.isNullOrBlank()) navController.navigate(NoteEditor(noteId = id))
                    }
                }
            },
            onOpenSettings = { navController.navigate(DonkeySettings) },
            onDismiss = { donkeySheetOpen = false },
            viewModel = donkeyViewModel,
        )
    }
    }
    }
}

private fun greetingFor(now: LocalTime): String = when (now.hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

/** A route drawn as a [FluidPage]: opaque, corners rounding while it moves, shared-element scopes provided. */
private inline fun <reified T : Any> NavGraphBuilder.fluidComposable(
    deepLinks: List<NavDeepLink> = emptyList(),
    noinline content: @Composable (NavBackStackEntry) -> Unit,
) {
    composable<T>(deepLinks = deepLinks) { entry -> FluidPage { content(entry) } }
}

private val ISLAND_GAP = 12.dp

private val NAV_ITEMS = TopLevelDestination.entries.map { FluidNavItem(it.label, it.icon, it.selectedIcon) }

@Composable
private fun glassIconButtonColors() = IconButtonDefaults.iconButtonColors(containerColor = glassColors(GlassLevel.Thin).fill)

// ----- page transitions -------------------------------------------------------------------------------------------

/** The tab a destination is the root of, or null for pushed screens (reader passages, editors, details). */
private fun NavDestination.tabIndex(): Int? =
    TopLevelDestination.entries.indexOfFirst { d -> hasRoute(d.route::class) }.takeIf { it >= 0 }

/** +1 / -1 when moving between tabs (towards the right / left of the island), null for a push or pop. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabDirection(): Int? {
    val from = initialState.destination.tabIndex() ?: return null
    val to = targetState.destination.tabIndex() ?: return null
    return if (to > from) 1 else if (to < from) -1 else null
}

/** Tabs glide sideways in the direction of the island's indicator; pushed pages grow out of the page beneath. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.fluidEnter(): EnterTransition {
    val dir = tabDirection()
    return if (dir != null) {
        slideInHorizontally(FluidSpring.morph()) { dir * it / 5 } + fadeIn(FluidSpring.gentle())
    } else {
        scaleIn(FluidSpring.morph(), initialScale = 0.92f) + fadeIn(FluidSpring.gentle())
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.fluidExit(): ExitTransition {
    val dir = tabDirection()
    return if (dir != null) {
        slideOutHorizontally(FluidSpring.morph()) { -dir * it / 5 } + fadeOut(FluidSpring.calm())
    } else {
        scaleOut(FluidSpring.morph(), targetScale = 0.96f) + fadeOut(FluidSpring.gentle())
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.fluidPopEnter(): EnterTransition {
    val dir = tabDirection()
    return if (dir != null) fluidEnter() else scaleIn(FluidSpring.morph(), initialScale = 0.96f) + fadeIn(FluidSpring.gentle())
}

/** Also what the predictive back gesture scrubs: the page shrinks toward ~0.9 under the finger, then lets go. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.fluidPopExit(): ExitTransition {
    val dir = tabDirection()
    return if (dir != null) fluidExit() else scaleOut(FluidSpring.morph(), targetScale = 0.9f) + fadeOut(FluidSpring.gentle())
}

/** Switches bottom-bar tabs the usual way: one copy of each tab, state saved and restored. */
private fun NavController.navigateTopLevel(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
