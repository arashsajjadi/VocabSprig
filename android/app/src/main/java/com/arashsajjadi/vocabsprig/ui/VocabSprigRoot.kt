package com.arashsajjadi.vocabsprig.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.arashsajjadi.vocabsprig.data.learner.SessionEntity
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.diagnostics.Diagnostics
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.LocalHinge
import com.arashsajjadi.vocabsprig.ui.common.awayFromHinge
import com.arashsajjadi.vocabsprig.learning.Practice
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.ui.about.AboutScreen
import com.arashsajjadi.vocabsprig.ui.about.DocumentScreen
import com.arashsajjadi.vocabsprig.ui.about.NoticesScreen
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.windowWidth
import com.arashsajjadi.vocabsprig.ui.learn.LearnScreen
import com.arashsajjadi.vocabsprig.ui.library.LibraryScreen
import com.arashsajjadi.vocabsprig.ui.library.SenseScreen
import com.arashsajjadi.vocabsprig.ui.onboarding.FirstPlanScreen
import com.arashsajjadi.vocabsprig.ui.onboarding.GoalScreen
import com.arashsajjadi.vocabsprig.ui.onboarding.PlacementScreen
import com.arashsajjadi.vocabsprig.ui.onboarding.PlanScreen
import com.arashsajjadi.vocabsprig.ui.onboarding.WelcomeScreen
import com.arashsajjadi.vocabsprig.ui.progress.MotivationRoute
import com.arashsajjadi.vocabsprig.ui.progress.ProgressActions
import com.arashsajjadi.vocabsprig.ui.progress.ProgressDetailsRoute
import com.arashsajjadi.vocabsprig.ui.progress.progressDestinations
import com.arashsajjadi.vocabsprig.ui.session.SessionEndScreen
import com.arashsajjadi.vocabsprig.ui.session.SessionScreen
import com.arashsajjadi.vocabsprig.ui.settings.SettingsScreen
import com.arashsajjadi.vocabsprig.ui.sources.AddSourceScreen
import com.arashsajjadi.vocabsprig.ui.sources.CollectionScreen
import com.arashsajjadi.vocabsprig.ui.sources.EntryScreen
import com.arashsajjadi.vocabsprig.ui.sources.SourcesScreen
import com.arashsajjadi.vocabsprig.ui.speech.PronunciationScreen
import com.arashsajjadi.vocabsprig.ui.speech.SpeechPacksScreen
import com.arashsajjadi.vocabsprig.ui.sync.DataRoute
import com.arashsajjadi.vocabsprig.ui.sync.DevicesRoute
import com.arashsajjadi.vocabsprig.ui.sync.JoinRoute
import com.arashsajjadi.vocabsprig.ui.sync.SyncEffects
import com.arashsajjadi.vocabsprig.ui.sync.syncDestinations
import com.arashsajjadi.vocabsprig.ui.sync.syncTitle
import com.arashsajjadi.vocabsprig.ui.today.TodayScreen
import com.arashsajjadi.vocabsprig.ui.tutor.ModelScreen
import com.arashsajjadi.vocabsprig.ui.tutor.SentenceScreen
import kotlin.reflect.KClass
import kotlinx.coroutines.launch

private const val SCREEN_FADE_MS = 150

/** Navigation labels stop growing at this text size, so four of them never break mid-word. */
private const val MAX_LABEL_SCALE = 1.3f

@Composable
private fun CappedFontScale(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, MAX_LABEL_SCALE))) {
        content()
    }
}

private enum class Tab(val label: String, val route: Any, val type: KClass<*>, val icon: @Composable () -> ImageVector) {
    TODAY("Today", TodayRoute, TodayRoute::class, { Icons.Default.Home }),
    LEARN("Learn", LearnRoute, LearnRoute::class, { Icons.Default.PlayArrow }),
    LIBRARY("Library", LibraryRoute, LibraryRoute::class, { Icons.Default.Search }),
    PROGRESS("Progress", ProgressRoute, ProgressRoute::class, { Icons.Default.DateRange }),
}

@Composable
fun VocabSprigRoot(graph: AppGraph) {
    val settings by graph.settings.flow.collectAsStateWithLifecycle<Settings?>(null)
    // Checking a voice takes a moment, so it starts before the first lesson needs it.
    LaunchedEffect(Unit) { graph.speaker.start() }
    val loaded = settings ?: return LoadingState("Opening")
    // Fixed for the life of the screen so finishing onboarding does not rebuild the graph underneath.
    val start = rememberSaveable { loaded.onboarded }
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    SyncEffects(graph, nav, entry)
    val tab = entry?.let { current -> Tab.entries.firstOrNull { current.destination.hasRoute(it.type) } }
    val hinge = LocalHinge.current
    val wide = hinge == null && windowWidth() >= 600.dp
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var profile by rememberSaveable { mutableStateOf<String?>(null) }
    var dialect by rememberSaveable { mutableStateOf<String?>(null) }
    var examName by rememberSaveable { mutableStateOf<String?>(null) }
    var taskTags by rememberSaveable { mutableStateOf<List<String>?>(null) }

    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    var pausedStart by remember { mutableStateOf<Pair<SessionEntity, SessionRequest>?>(null) }

    fun startNow(request: SessionRequest, replacing: Boolean = false) {
        scope.launch {
            when (val result = graph.sessions.start(request, replacing)) {
                is StartResult.Started -> nav.navigate(SessionRoute(result.sessionId))
                StartResult.NothingToLearn -> message(
                    when {
                        request.practice != null -> "None of those words has a matching exercise yet."
                        request.reviewOnly -> "No reviews are due right now."
                        else -> "Nothing is due and there are no new words here. Try another topic."
                    },
                )
                StartResult.NoGoal -> nav.navigate(GoalRoute)
            }
        }
    }

    /** Asking for something else never reopens a paused lesson in its place, or ends it, without saying so. */
    fun startSession(request: SessionRequest) {
        scope.launch {
            // "The next lesson" is the paused one; anything asked for by name needs the learner's choice.
            val paused = if (request == SessionRequest()) null else graph.sessions.openSession()
            if (paused == null) startNow(request) else pausedStart = paused to request
        }
    }

    pausedStart?.let { (paused, request) ->
        AppDialog(
            onDismissRequest = { pausedStart = null },
            title = { Text(if (paused.kind == "placement") "Your check is paused" else "A lesson is paused") },
            text = { Text("${paused.title}. Resume it, or end it and start the new one. Your answers are kept.") },
            confirmButton = {
                TextButton(onClick = { pausedStart = null; startNow(request, replacing = true) }) { Text("End it and start") }
            },
            dismissButton = {
                TextButton(onClick = { pausedStart = null; nav.navigate(SessionRoute(paused.id)) }) { Text("Resume") }
            },
        )
    }

    fun checkWriting(handoff: TutorHandoff) {
        graph.tutorHandoff = handoff
        nav.navigate(SentenceRoute(handoff.senseId))
    }

    fun backToToday() {
        if (!nav.popBackStack(TodayRoute, inclusive = false)) nav.navigate(TodayRoute) { popUpTo(0) }
    }

    fun startPlacement() {
        scope.launch {
            when (val result = graph.sessions.startPlacement()) {
                is StartResult.Started -> nav.navigate(SessionRoute(result.sessionId))
                StartResult.NothingToLearn -> message("There are no new words left to check.")
                StartResult.NoGoal -> nav.navigate(GoalRoute)
            }
        }
    }

    // A reminder's "Start a short review": five minutes of what is due, once.
    val shortReview by graph.shortReviewRequested.collectAsStateWithLifecycle()
    LaunchedEffect(shortReview, entry) {
        val destination = entry?.destination ?: return@LaunchedEffect
        if (!shortReview || !loaded.onboarded) return@LaunchedEffect
        graph.shortReviewRequested.value = false
        if (!destination.hasRoute(SessionRoute::class)) startSession(SessionRequest(reviewOnly = true, minutes = 5))
    }

    // A lesson arranges itself around a hinge; every other screen keeps to one side of it.
    val inSession = entry?.destination?.hasRoute(SessionRoute::class) == true
    Row(Modifier.fillMaxSize().awayFromHinge(hinge.takeUnless { inSession })) {
        if (wide && tab != null) {
            CappedFontScale {
                NavigationRail {
                    Tab.entries.forEach { item ->
                        NavigationRailItem(
                            selected = item == tab,
                            onClick = { nav.switchTo(item) },
                            icon = { Icon(item.icon(), contentDescription = null) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            topBar = { TopBar(nav, entry, tab) },
            bottomBar = {
                if (!wide && tab != null) {
                    CappedFontScale {
                        NavigationBar {
                            Tab.entries.forEach { item ->
                                NavigationBarItem(
                                    selected = item == tab,
                                    onClick = { nav.switchTo(item) },
                                    icon = { Icon(item.icon(), contentDescription = null) },
                                    label = { Text(item.label) },
                                )
                            }
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar, if (inSession) Modifier.awayFromHinge(hinge) else Modifier) },
        ) { padding ->
            // The session screen draws its own bar and insets.
            Box(if (inSession) Modifier.fillMaxSize() else Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
                // One short fade between screens; Compose follows the system's animator scale, so "off" means none.
                NavHost(
                    nav,
                    startDestination = if (start) TodayRoute else WelcomeRoute,
                    enterTransition = { fadeIn(tween(SCREEN_FADE_MS)) },
                    exitTransition = { fadeOut(tween(SCREEN_FADE_MS)) },
                ) {
                    composable<WelcomeRoute> {
                        WelcomeScreen(onStart = { nav.navigate(GoalRoute) }, onRestore = { nav.navigate(JoinRoute) })
                    }
                    composable<GoalRoute> {
                        GoalScreen(
                            graph, profile, onSelect = { profile = it }, dialect, onDialect = { dialect = it },
                            examName, onExamName = { examName = it },
                            taskTags, onTaskTags = { taskTags = ArrayList(it) },
                            onContinue = { nav.navigate(PlanRoute) },
                        )
                    }
                    composable<PlanRoute> {
                        val chosen = profile
                        val current = chosen ?: rememberGoalProfile(graph)
                        if (current == null) {
                            LoadingState()
                        } else {
                            PlanScreen(graph, current, dialect, examName, taskTags, onSaved = {
                                scope.launch {
                                    val first = !graph.settings.current().onboarded
                                    if (first) graph.settings.update { it.copy(onboarded = true) }
                                    // There is no Today behind after setup or an undone restore, so it is opened.
                                    if (!nav.popBackStack(TodayRoute, inclusive = false)) {
                                        nav.navigate(TodayRoute) { popUpTo(0) }
                                        // Setup is over; nothing else is asked before the first lesson.
                                        if (first) nav.navigate(FirstPlanRoute)
                                    }
                                }
                            })
                        }
                    }
                    composable<TodayRoute> {
                        TodayScreen(
                            graph,
                            onStartLesson = { startSession(SessionRequest()) },
                            onReview = { startSession(SessionRequest(reviewOnly = true)) },
                            onContinue = { nav.navigate(SessionRoute(it)) },
                            onPlacement = { nav.navigate(PlacementRoute) },
                            onAudit = { startSession(SessionRequest(audit = true)) },
                            onEditGoal = { nav.navigate(GoalRoute) },
                            onBrowse = { nav.switchTo(Tab.LEARN) },
                        )
                    }
                    composable<PlacementRoute> {
                        PlacementScreen(
                            graph,
                            onBegin = ::startPlacement,
                            onResume = { nav.navigate(SessionRoute(it)) },
                            onSkip = {
                                nav.popBackStack<PlacementRoute>(inclusive = true)
                                startSession(SessionRequest())
                            },
                        )
                    }
                    composable<FirstPlanRoute> {
                        // The curated first lesson.
                        val request = SessionRequest()
                        FirstPlanScreen(
                            graph, request,
                            onStart = { startSession(request) },
                            onCheckLevel = { nav.navigate(PlacementRoute) },
                            onChangeTopic = { nav.switchTo(Tab.LEARN) },
                        )
                    }
                    composable<LearnRoute> {
                        LearnScreen(
                            graph,
                            onStartLesson = { collection, theme -> startSession(SessionRequest(collection, theme)) },
                            onReview = { startSession(SessionRequest(reviewOnly = true)) },
                            onPractise = { startSession(SessionRequest(practice = it)) },
                            onContinue = { nav.navigate(SessionRoute(it)) },
                            onPlacement = { nav.navigate(PlacementRoute) },
                            onSentences = { nav.navigate(SentenceRoute()) },
                            onPronunciation = { nav.navigate(PronunciationRoute()) },
                        )
                    }
                    composable<LibraryRoute> {
                        // Wide windows show the chosen word beside the list.
                        val twoPane = windowWidth() >= 840.dp
                        var selected by rememberSaveable { mutableStateOf<String?>(null) }
                        val detail: @Composable (String) -> Unit = { id ->
                            SenseScreen(
                                graph, id,
                                onBack = { selected = null },
                                onOpen = { other -> selected = other },
                                onEdit = { entry -> nav.navigate(EntryRoute(entry)) },
                                onAskTutor = { nav.navigate(SentenceRoute(it)) },
                                onPronounce = { nav.navigate(PronunciationRoute(it)) },
                                onPractise = { word -> startSession(SessionRequest(practice = Practice.Words(setOf(word)))) },
                            )
                        }
                        Row {
                            Box(Modifier.weight(1f)) {
                                LibraryScreen(
                                    graph,
                                    onAddSource = { nav.navigate(AddSourceRoute) },
                                    onSources = { nav.navigate(SourcesRoute) },
                                ) { if (twoPane) selected = it else nav.navigate(SenseRoute(it)) }
                            }
                            if (twoPane) {
                                VerticalDivider()
                                Box(Modifier.weight(1.2f)) {
                                    val id = selected
                                    if (id == null) {
                                        Secondary("Choose a word to see it here.", Modifier.align(Alignment.Center))
                                    } else {
                                        key(id) { detail(id) }
                                    }
                                }
                            }
                        }
                    }
                    progressDestinations(
                        graph, nav,
                        ProgressActions(
                            practise = ::startSession,
                            resume = { nav.navigate(SessionRoute(it)) },
                            setGoal = { nav.navigate(GoalRoute) },
                            findStartingPoint = { nav.navigate(PlacementRoute) },
                            message = ::message,
                        ),
                    )
                    composable<SenseRoute> {
                        SenseScreen(
                            graph, it.toRoute<SenseRoute>().senseId,
                            onBack = { nav.popBackStack() },
                            onOpen = { other -> nav.navigate(SenseRoute(other)) },
                            onEdit = { id -> nav.navigate(EntryRoute(id)) },
                            onAskTutor = { nav.navigate(SentenceRoute(it)) },
                            onPronounce = { nav.navigate(PronunciationRoute(it)) },
                            onPractise = { id -> startSession(SessionRequest(practice = Practice.Words(setOf(id)))) },
                        )
                    }
                    composable<SourcesRoute> {
                        SourcesScreen(graph, onAdd = { nav.navigate(AddSourceRoute) }) { nav.navigate(CollectionRoute(it)) }
                    }
                    composable<AddSourceRoute> {
                        AddSourceScreen(
                            graph,
                            onOpenCollection = { nav.navigate(CollectionRoute(it)) { popUpTo<AddSourceRoute> { inclusive = true } } },
                            onDone = { nav.popBackStack() },
                        )
                    }
                    composable<CollectionRoute> {
                        CollectionScreen(
                            graph, it.toRoute<CollectionRoute>().collectionId,
                            onOpenWord = { id -> nav.navigate(SenseRoute(id)) },
                            onEditEntry = { id -> nav.navigate(EntryRoute(id)) },
                            onStartLesson = { id -> startSession(SessionRequest(collectionId = id)) },
                            onRemoved = { nav.popBackStack() },
                        )
                    }
                    composable<EntryRoute> { EntryScreen(graph, it.toRoute<EntryRoute>().entryId) { nav.popBackStack() } }
                    composable<SessionRoute> { backStack ->
                        val id = backStack.toRoute<SessionRoute>().sessionId
                        SessionScreen(
                            graph, id,
                            onFinished = {
                                nav.navigate(SessionEndRoute(id)) { popUpTo<SessionRoute> { inclusive = true } }
                            },
                            onExit = { backToToday() },
                            onCheckWriting = ::checkWriting,
                            onPronounce = { nav.navigate(PronunciationRoute(it)) },
                            onAskTutor = { nav.navigate(SentenceRoute(it)) },
                        )
                    }
                    composable<SentenceRoute> {
                        SentenceScreen(
                            graph, it.toRoute<SentenceRoute>().senseId,
                            onSetUp = { nav.navigate(TutorModelRoute) },
                            onToday = { nav.switchTo(Tab.TODAY) },
                        )
                    }
                    composable<TutorModelRoute> {
                        ModelScreen(graph, onTryIt = { nav.navigate(SentenceRoute()) })
                    }
                    composable<SpeechPacksRoute> { SpeechPacksScreen(graph) }
                    composable<PronunciationRoute> {
                        PronunciationScreen(
                            graph, it.toRoute<PronunciationRoute>().senseId,
                            onSounds = { startSession(SessionRequest(practice = Practice.OneSkill(Skill.PRONUNCIATION))) },
                        )
                    }
                    composable<SessionEndRoute> {
                        SessionEndScreen(
                            graph, it.toRoute<SessionEndRoute>().sessionId,
                            onDone = { backToToday() },
                            onMore = {
                                backToToday()
                                startSession(SessionRequest())
                            },
                            onStartLearning = {
                                backToToday()
                                startSession(SessionRequest())
                            },
                        )
                    }
                    composable<SettingsRoute> {
                        SettingsScreen(
                            graph,
                            onGoal = {
                                scope.launch {
                                    profile = graph.store.activeGoal()?.profileId
                                    dialect = null
                                    examName = null
                                    taskTags = null
                                    nav.navigate(GoalRoute)
                                }
                            },
                            onSentenceFeedback = { nav.navigate(TutorModelRoute) },
                            onSync = { nav.navigate(DevicesRoute) },
                            onAbout = { nav.navigate(AboutRoute) },
                        )
                    }
                    composable<AboutRoute> {
                        AboutScreen(
                            onDocument = { nav.navigate(DocumentRoute(it)) },
                            onNotices = { nav.navigate(NoticesRoute) },
                            onSpeechDownloads = { nav.navigate(SpeechPacksRoute) },
                            onDeleteData = { nav.navigate(DataRoute) },
                            onDiagnostics = if (Diagnostics.AVAILABLE) ({ nav.navigate(DiagnosticsRoute) }) else null,
                        )
                    }
                    composable<DocumentRoute> { DocumentScreen(it.toRoute<DocumentRoute>().file) }
                    composable<NoticesRoute> { NoticesScreen() }
                    if (Diagnostics.AVAILABLE) composable<DiagnosticsRoute> { Diagnostics.Screen(graph) }
                    syncDestinations(graph, nav, scope)
                }
            }
        }
    }
}

@Composable
private fun rememberGoalProfile(graph: AppGraph): String? {
    val profile by androidx.compose.runtime.produceState<String?>(null) {
        value = graph.store.activeGoal()?.profileId ?: "general"
    }
    return profile
}

private fun NavHostController.switchTo(tab: Tab) {
    navigate(tab.route) {
        popUpTo(TodayRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(nav: NavHostController, entry: NavBackStackEntry?, tab: Tab?) {
    val destination = entry?.destination ?: return
    // Onboarding start and sessions have their own layout.
    if (destination.hasRoute(WelcomeRoute::class) || destination.hasRoute(SessionRoute::class) ||
        destination.hasRoute(SessionEndRoute::class)
    ) {
        return
    }
    val title = tab?.label ?: syncTitle(destination) ?: when {
        destination.hasRoute(GoalRoute::class) -> "Goal"
        destination.hasRoute(PlanRoute::class) -> "Plan"
        destination.hasRoute(PlacementRoute::class) -> "Starting point"
        destination.hasRoute(FirstPlanRoute::class) -> "Lesson plan"
        destination.hasRoute(SenseRoute::class) -> "Word"
        destination.hasRoute(ProgressDetailsRoute::class) -> "Details"
        destination.hasRoute(MotivationRoute::class) -> "Habits and milestones"
        destination.hasRoute(SettingsRoute::class) -> "Settings"
        destination.hasRoute(AboutRoute::class) -> "About"
        destination.hasRoute(NoticesRoute::class) -> "Third-party notices"
        destination.hasRoute(DocumentRoute::class) -> "VocabSprig"
        destination.hasRoute(DiagnosticsRoute::class) -> "Diagnostics"
        destination.hasRoute(SourcesRoute::class) -> "My sources"
        destination.hasRoute(AddSourceRoute::class) -> "Add a learning source"
        destination.hasRoute(CollectionRoute::class) -> "List"
        destination.hasRoute(EntryRoute::class) -> "Your entry"
        destination.hasRoute(SentenceRoute::class) -> "Sentence practice"
        destination.hasRoute(TutorModelRoute::class) -> "AI sentence checker"
        destination.hasRoute(SpeechPacksRoute::class) -> "Speech downloads"
        destination.hasRoute(PronunciationRoute::class) -> "Pronunciation practice"
        else -> ""
    }
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            if (tab == null && nav.previousBackStackEntry != null) {
                IconButton(onClick = { if (back != null) back.onBackPressed() else nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
            }
        },
        actions = {
            if (tab != null) {
                IconButton(onClick = { nav.navigate(SettingsRoute) }) { Icon(Icons.Default.Settings, "Settings") }
            }
        },
    )
}
