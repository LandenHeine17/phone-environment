package dev.landen.env

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.looks.HomeBackdrop
import dev.landen.env.plane.HomePlane
import dev.landen.env.plane.Field
import dev.landen.env.looks.FieldStyle
import dev.landen.env.plane.PlaneMap
import dev.landen.env.plane.Room
import dev.landen.env.plane.rememberPlaneCamera
import dev.landen.env.review.ReviewScreen
import kotlinx.coroutines.CancellationException
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.landen.env.core.ui.LocalHapticsOn
import dev.landen.env.feedback.FeedbackScreen
import dev.landen.env.gmail.GmailClient
import dev.landen.env.todo.TodoSyncNote
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.landen.env.backup.BackupScreen
import dev.landen.env.cards.Schedules
import dev.landen.env.core.EnvSettings
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.debug.InjectorScreen
import dev.landen.env.debug.RawLogScreen
import dev.landen.env.feed.DismissedScreen
import dev.landen.env.feed.FeedScreen
import dev.landen.env.feed.FeedViewModel
import dev.landen.env.home.HomeBanner
import dev.landen.env.home.HomeCards
import dev.landen.env.home.HomeScreen
import dev.landen.env.home.HomeViewModel
import dev.landen.env.home.LocalIconCache
import dev.landen.env.home.SearchScreen
import dev.landen.env.home.SearchShortcut
import dev.landen.env.modes.ModeEditScreen
import dev.landen.env.modes.ModePickerSheet
import dev.landen.env.modes.ModesScreen
import dev.landen.env.modes.Rule
import dev.landen.env.modes.RuleType
import dev.landen.env.notifications.EnvNotificationListener
import dev.landen.env.settings.CardSettingsScreen
import dev.landen.env.settings.DeveloperScreen
import dev.landen.env.settings.FeedSettingsScreen
import dev.landen.env.settings.SettingsSheet
import dev.landen.env.settings.SetupScreen
import dev.landen.env.settings.SystemChecks
import dev.landen.env.settings.startSafely
import dev.landen.env.todo.TodoScreen
import dev.landen.env.todo.TodoViewModel
import dev.landen.env.update.UpdateState
import dev.landen.env.update.homeBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What Home knows about the phone's setup, re-read on every resume. */
private data class SystemState(
    val isDefaultHome: Boolean = true,
    val notificationAccess: Boolean = true,
    val everGranted: Boolean = false,
    val listenerDownLong: Boolean = false,
    val batteryExempt: Boolean = true,
    val fineLocation: Boolean = true,
    val bluetooth: Boolean = true,
    val calendar: Boolean = true,
    val locationOn: Boolean = true,
)

/**
 * The one activity. It's the HOME activity, so pressing Home always lands here.
 * Back on Home does nothing; back anywhere else goes up one level.
 *
 * Nothing here waits on the database: Home draws from the app list and small prefs files, and
 * everything that needs storage is wrapped so a broken database only hides that one part.
 */
class MainActivity : ComponentActivity() {

    private val container get() = (application as EnvApp).container
    private val viewModel: HomeViewModel by viewModels { HomeViewModel.factory(container) }
    private val feedViewModel: FeedViewModel by viewModels { FeedViewModel.factory(container, applicationContext) }
    private val todoViewModel: TodoViewModel by viewModels { TodoViewModel.factory(container) }

    private var screen by mutableStateOf(Screen.Home)
    private var settingsOpen by mutableStateOf(false)
    private var modePickerOpen by mutableStateOf(false)
    private var editingModeId by mutableStateOf<Long?>(null)
    /** The screen you were on when you opened Feedback, saved with each note. */
    private var feedbackFrom by mutableStateOf(Screen.Home)
    private var system by mutableStateOf(SystemState())
    /** Bumped by a Home press, so the camera flies back even if `screen` already says Home. */
    private var flyHome by mutableIntStateOf(0)

    private val bannerPrefs by lazy { getSharedPreferences("home_banners", MODE_PRIVATE) }
    private var batteryBannerDismissed by mutableStateOf(false)

    private val homeRoleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshSystem() }
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // Android stops showing the prompt after two "Don't allow"s, so fall back to the app's settings page.
        if (result.isNotEmpty() && result.values.any { !it }) startSafely(SystemChecks.appInfoIntent(this))
        refreshSystem()
        container.modes.refreshSoon()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        batteryBannerDismissed = bannerPrefs.getBoolean("battery_dismissed", false)
        openFromIntent(intent)

        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val active by container.modes.active.collectAsStateWithLifecycle()
            val safeMode by container.safeMode.on.collectAsStateWithLifecycle()
            val looks by container.looks.looks.collectAsStateWithLifecycle()
            val photoVersion by container.looks.photoVersion.collectAsStateWithLifecycle()
            val fastAnimations by container.extras.fastAnimations.collectAsStateWithLifecycle()
            val look = looks[active.mode.id] ?: ModeLook()
            val maxPx = remember { resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) } }
            // Bumped each time you float back to Home (an album set to "each visit" moves on then).
            var homeVisits by remember { mutableIntStateOf(0) }
            val photo by produceState<ImageBitmap?>(null, active.mode.id, photoVersion, look.backdrop, look.albumEvery) {
                when (look.backdrop) {
                    Backdrop.Photo -> value = withContext(Dispatchers.IO) { container.looks.loadPhoto(active.mode.id, maxPx)?.asImageBitmap() }
                    Backdrop.Album -> {
                        val photos = withContext(Dispatchers.IO) { container.looks.albumPhotos(active.mode.id) }
                        if (photos.isEmpty()) { value = null; return@produceState }
                        suspend fun show(i: Int) {
                            val p = photos[((i % photos.size) + photos.size) % photos.size]
                            withContext(Dispatchers.IO) { container.looks.loadUri(p, maxPx)?.asImageBitmap() }?.let { value = it }
                        }
                        val every = look.albumEvery
                        // Only while you can see it: no photo work with the screen off or another app open.
                        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                            if (every <= 0) {
                                val start = (Math.random() * photos.size).toInt()
                                snapshotFlow { homeVisits }.collect { v -> show(start + v) }
                            } else {
                                val period = every * 60_000L
                                while (true) {
                                    val now = System.currentTimeMillis()
                                    show((now / period).toInt())
                                    delay(period - now % period)
                                }
                            }
                        }
                    }
                    else -> value = null
                }
            }
            // Shizuku extras (grayscale, quiet status bar, animation speed) follow the mode. No-op unless set up.
            LaunchedEffect(active.mode.id, look, safeMode, fastAnimations) {
                withContext(Dispatchers.IO) { runCatching { container.extras.applyFor(look, safeMode) } }
            }
            LaunchedEffect(settings.showPrivateSpace) { container.apps.refresh() }

            EnvTheme(accent = if (settings.modeTint) Color(active.mode.accent) else null) {
                CompositionLocalProvider(LocalIconCache provides container.icons, LocalHapticsOn provides settings.haptics) {
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    val update by container.updates.state.collectAsStateWithLifecycle()
                    val gmail by container.gmail.state.collectAsStateWithLifecycle()
                    val privateSpace by container.apps.privateSpace.collectAsStateWithLifecycle()
                    val dbReset by container.dbHolder.wasReset.collectAsStateWithLifecycle()
                    val dbDown by container.dbHolder.unavailable.collectAsStateWithLifecycle()
                    val rules by remember { container.modeRepository.observeRules().catch { emit(emptyList()) } }
                        .collectAsStateWithLifecycle(emptyList())

                    val reviewCount by remember { container.ideas.observeReviewCount().catch { emit(0) } }
                        .collectAsStateWithLifecycle(0)
                    val tasks by container.tasksSync.state.collectAsStateWithLifecycle()
                    val lastAuto by remember { container.ideas.observeLastAutoAdded().catch { emit(null) } }
                        .collectAsStateWithLifecycle(null)
                    var hiddenAuto by rememberSaveable { mutableLongStateOf(-1L) }
                    // Bumped each time you float back to Home, so its bubbles drift into place.
                    var homeArrivals by remember { mutableIntStateOf(0) }
                    val roomLayout = remember(settings.roomLayout) { dev.landen.env.plane.RoomLayout.decode(settings.roomLayout) }
                    val camera = rememberPlaneCamera(layout = roomLayout)
                    camera.onLayoutChange = { next -> container.settings.update { it.copy(roomLayout = next.encode()) } }
                    val haptics = rememberHaptics()
                    camera.onHalfway = { haptics.tick() }
                    val fieldStyle = remember(active.mode.name) { FieldStyle.forMode(active.mode.name) }
                    camera.stiffness = fieldStyle.stiffness
                    camera.onSettle = { room ->
                        // The camera committed to a room (a drag, Back, or a fly-to). Sheets stay as they are.
                        if (screen.room != null) {
                            if (room == Room.Feedback && screen != Screen.Feedback) feedbackFrom = screen
                            screen = Screen.of(room)
                        }
                        if (room == Room.Home) { homeArrivals++; homeVisits++ }
                        // M14: To-do and Home pull Google Tasks (at most every 5 minutes, only when connected).
                        if (room == Room.Todo || room == Room.Home) container.tasksSync.refresh()
                    }
                    // A card, a notification, a sheet's Back or Settings → To-do moves the camera to that room.
                    val targetRoom = screen.room
                    LaunchedEffect(targetRoom) {
                        if (targetRoom != null && targetRoom != camera.settled) camera.flyTo(targetRoom)
                    }
                    // Home press (or swipe-home) while already here: fly back to Home from anywhere.
                    LaunchedEffect(flyHome) { if (flyHome > 0) camera.flyTo(Room.Home) }

                    // Back on a sheet goes up one level; on Home it does nothing, like a normal launcher.
                    BackHandler(enabled = screen.room == null) { screen = screen.parent }
                    BackHandler(enabled = screen == Screen.Home) { }
                    // Back in a room moves the camera one room toward Home. With predictive back the camera
                    // leans with your thumb, so you can peek and cancel.
                    PredictiveBackHandler(enabled = screen.room != null && screen != Screen.Home && !camera.overviewOn) { progress ->
                        val target = PlaneMap.backTarget(camera.settled, camera.cameFrom) ?: Room.Home
                        try {
                            progress.collect { e -> camera.peek(target, e.progress) }
                            screen = Screen.of(target)
                            camera.flyTo(target)
                        } catch (e: CancellationException) {
                            camera.cancelPeek()
                            throw e
                        }
                    }

                    // Back in the zoomed-out view floats you back into the room you were in.
                    BackHandler(enabled = camera.overviewOn && screen.room != null) { camera.closeOverview() }

                    HomePlane(
                        camera = camera,
                        accent = Color(active.mode.accent),
                        background = { Field(camera, look = look, accent = Color(active.mode.accent), style = fieldStyle) },
                        onEditRooms = {
                            camera.closeOverview()
                            screen = Screen.Rooms
                        },
                    ) { room ->
                        val home = { screen = Screen.Home }
                        when (room) {
                            Room.Home -> HomeScreen(
                                state = state,
                                banners = banners(update, settings, system, safeMode, dbReset, dbDown, rules),
                                cards = {
                                    // Safe mode: plain Home, no cards.
                                    if (!safeMode) {
                                        HomeCards(
                                            container = container,
                                            onOpenCardSettings = { screen = Screen.CardSettings },
                                            onOpenSetup = { screen = Screen.Setup },
                                            order = active.mode.cards,
                                            onOpenTodo = { screen = Screen.Todo },
                                        )
                                    }
                                },
                                onOpenSearch = { screen = Screen.Search },
                                onOpenFeed = { screen = Screen.Feed },
                                onOpenTodo = { screen = Screen.Todo },
                                onOpenSettings = { settingsOpen = true },
                                onLaunch = { key -> launch(key) },
                                onTogglePin = viewModel::togglePin,
                                onAppInfo = container.apps::openAppInfo,
                                mode = active,
                                onOpenModePicker = { modePickerOpen = true },
                                onOpenFeedback = { openFeedback(Screen.Home) },
                                look = look,
                                photo = photo,
                                showBackdrop = true,
                                arrivals = homeArrivals,
                                reviewCount = reviewCount,
                                onOpenReview = { screen = Screen.Review },
                                autoAdded = lastAuto?.takeIf { it.id != hiddenAuto }?.let { "Added ${it.title} to ${it.calendar}" },
                                onUndoAutoAdded = {
                                    val id = lastAuto?.id
                                    if (id != null) lifecycleScope.launch {
                                        val why = container.ideas.undo(id)
                                        android.widget.Toast.makeText(this@MainActivity, why ?: "Removed. It's back in Review.", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onHideAutoAdded = { hiddenAuto = lastAuto?.id ?: -1L },
                            )
                            Room.Search -> SearchScreen(
                                state = state,
                                onQueryChange = viewModel::setQuery,
                                onLaunch = { key ->
                                    launch(key)
                                    screen = Screen.Home
                                },
                                onTogglePin = viewModel::togglePin,
                                onAppInfo = container.apps::openAppInfo,
                                onShortcut = { shortcut -> onSearchShortcut(shortcut) },
                                privateLocked = privateSpace.exists && privateSpace.locked && settings.showPrivateSpace,
                                active = camera.settled == Room.Search && screen == Screen.Search,
                            )
                            Room.Feed -> {
                                LaunchedEffect(Unit) { container.gmail.refresh() }
                                FeedScreen(
                                    viewModel = feedViewModel,
                                    onClose = home,
                                    onOpenDismissed = { screen = Screen.Dismissed },
                                    onOpenLearned = { screen = Screen.Learned },
                                    onOpenAccessSettings = { screen = Screen.Setup },
                                    gmail = gmail,
                                    onOpenGmail = { container.launchPackage(GmailClient.GMAIL_PACKAGE) },
                                    onFixGmail = { screen = Screen.Setup },
                                )
                            }
                            Room.Todo -> TodoScreen(
                                viewModel = todoViewModel,
                                onClose = home,
                                onOpenFeedback = { openFeedback(Screen.Todo) },
                                syncNote = TodoSyncNote.of(tasks, System.currentTimeMillis()),
                                onSyncNow = { container.tasksSync.refresh(0) },
                            )
                            Room.Feedback -> FeedbackScreen(container, fromScreen = feedbackFrom.title, onBack = home)
                            Room.Review -> ReviewScreen(container, onBack = {
                                screen = Screen.of(PlaneMap.backTarget(Room.Review, camera.cameFrom) ?: Room.Home)
                            })
                            Room.Calendar -> dev.landen.env.rooms.CalendarRoom(container, onOpenSetup = { screen = Screen.Setup })
                            Room.Notes -> dev.landen.env.rooms.NotesRoom(container)
                            Room.Music -> dev.landen.env.rooms.MusicRoom(container, onOpenApp = { pkg -> container.launchPackage(pkg) })
                            Room.Weather -> dev.landen.env.rooms.WeatherRoom(container, onOpenSetup = { screen = Screen.Setup })
                            Room.Apps -> dev.landen.env.rooms.AppsRoom(container)
                        }
                    }

                    // Settings, Setup, Modes and the other deep screens open as sheets over whatever room you're in.
                    AnimatedContent(
                        targetState = screen.takeIf { it.room == null },
                        transitionSpec = { sheetTransition(initialState, targetState) },
                        label = "sheets",
                    ) { current ->
                        if (current != null) {
                            // Touches stop at the sheet, so a drag here never moves the camera underneath.
                            Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
                                val back = { screen = current.parent }
                                when (current) {
                                    Screen.Dismissed -> DismissedScreen(container, onBack = back)
                                    Screen.Learned -> dev.landen.env.settings.LearnedScreen(container, onBack = back)
                                    Screen.Setup -> SetupScreen(container, onBack = back, onOpenCardSettings = { screen = Screen.CardSettings })
                                    Screen.FeedSettings -> FeedSettingsScreen(container, onBack = back)
                                    Screen.CardSettings -> CardSettingsScreen(container, onBack = back)
                                    Screen.Developer -> DeveloperScreen(
                                        container,
                                        onBack = back,
                                        onOpenRawLog = { screen = Screen.RawLog },
                                        onOpenInjector = { screen = Screen.Injector },
                                    )
                                    Screen.RawLog -> RawLogScreen(container, onBack = back)
                                    Screen.Injector -> InjectorScreen(container, onBack = back)
                                    Screen.Modes -> ModesScreen(container, onBack = back, onEdit = { id ->
                                        editingModeId = id
                                        screen = Screen.ModeEdit
                                    })
                                    Screen.ModeEdit -> ModeEditScreen(container, editingModeId, onBack = back)
                                    Screen.Backup -> BackupScreen(container, onBack = back)
                                    Screen.CalendarIdeas -> dev.landen.env.settings.CalendarIdeasScreen(container, onBack = back)
                                    Screen.Rooms -> dev.landen.env.settings.RoomsScreen(container, onBack = back)
                                    else -> Unit
                                }
                            }
                        }
                    }

                    if (settingsOpen) {
                        SettingsSheet(
                            updateState = update,
                            settings = settings,
                            onChangeSettings = { block -> container.settings.update(block) },
                            onCheckForUpdates = { container.updates.check() },
                            onInstallUpdate = { installIfAvailable(update) },
                            onOpen = { target ->
                                settingsOpen = false
                                if (target == Screen.Feedback) openFeedback(Screen.Home) else screen = target
                            },
                            onSwitchHomeApp = { openHomeAppSettings() },
                            onDismiss = { settingsOpen = false },
                        )
                    }

                    if (modePickerOpen) {
                        ModePickerSheet(
                            container = container,
                            onDismiss = { modePickerOpen = false },
                            onEditModes = {
                                modePickerOpen = false
                                screen = Screen.Modes
                            },
                        )
                    }
                }
            }
        }

        // Background jobs (hourly weather, daily cleanup), started a few seconds after Home is up.
        lifecycleScope.launch {
            delay(5_000)
            runCatching { Schedules.ensure(applicationContext) }
            runCatching { if (container.tasksSync.isOn) dev.landen.env.tasks.TasksSync.schedule(applicationContext) }
        }

        // Modes: checked when Home comes up and once a minute while the app is on screen. Nothing
        // runs in the background for modes, so they cost no battery while the phone is in your pocket.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    withContext(Dispatchers.Default) { runCatching { container.modes.evaluate() } }
                    delay(60_000)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home (or swiping home) while already here returns to Home.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            screen = Screen.Home
            flyHome++
            settingsOpen = false
            modePickerOpen = false
        }
        openFromIntent(intent)
    }

    /** The Feed-over-apps window can send you to a screen here (Setup, Recently dismissed). */
    private fun openFromIntent(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_SCREEN)) {
            SCREEN_SETUP -> screen = Screen.Setup
            SCREEN_DISMISSED -> screen = Screen.Dismissed
            SCREEN_FEED -> screen = Screen.Feed
            SCREEN_REVIEW -> screen = Screen.Review
            else -> return
        }
        intent.removeExtra(EXTRA_SCREEN)
        settingsOpen = false
        modePickerOpen = false
    }

    private fun openFeedback(from: Screen) {
        feedbackFrom = from
        screen = Screen.Feedback
    }

    /** A widget's own setup screen (Apps room) reports back here. */
    @Deprecated("AppWidgetHost starts the setup screen with startActivityForResult")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == dev.landen.env.rooms.Widgets.REQUEST_CONFIGURE) container.widgets.onConfigureResult(resultCode == RESULT_OK)
    }

    override fun onStart() {
        super.onStart()
        runCatching { container.music.start() }
        container.widgets.start()
        runCatching { container.edgeHandle.screenVisible("home", true) }
    }

    override fun onStop() {
        super.onStop()
        runCatching { container.music.stop() }
        container.widgets.stop()
        runCatching { container.edgeHandle.screenVisible("home", false) }
    }

    override fun onResume() {
        super.onResume()
        // Voice launch: Home on screen is when Android lets the twist keep-alive service start.
        runCatching { container.twist.sync() }
        container.updates.checkIfDue() // runs in the background after a delay
        refreshSystem()
        runCatching { container.extras.refresh() }
        if (screen == Screen.Feed) feedViewModel.refreshAccess()
        // M13: ideas waiting on the model get read while you look (no-op without a model).
        runCatching { if (container.settings.current.modelOn) container.modelRunner.wakeIfWaiting() }
        container.appScope.launch {
            runCatching { if (container.weather.isConfigured()) container.weather.refresh() }
        }
    }

    private fun onSearchShortcut(shortcut: SearchShortcut) {
        when (shortcut) {
            SearchShortcut.OpenSettings -> {
                screen = Screen.Home
                settingsOpen = true
            }
            SearchShortcut.OpenModes -> screen = Screen.Modes
            SearchShortcut.OpenFeedback -> openFeedback(Screen.Search)
            SearchShortcut.UnlockPrivateSpace -> {
                if (!container.apps.unlockPrivateSpace()) screen = Screen.Setup
            }
            is SearchShortcut.AddTodo -> {
                container.appScope.launch { runCatching { container.todos.addManual(shortcut.text) } }
                screen = Screen.Todo
            }
        }
    }

    private fun refreshSystem() {
        val access = SystemChecks.hasNotificationAccess(this)
        val health = container.health
        if (access && !health.everGranted) health.everGranted = true
        if (!access && health.everGranted) {
            // Access was turned off: the raw log is debug data, so don't keep it around.
            container.appScope.launch { runCatching { container.feedRepository.purgeRawLog() } }
        }
        val sensors = container.modeSensors
        system = SystemState(
            isDefaultHome = SystemChecks.isDefaultHome(this),
            notificationAccess = access,
            everGranted = health.everGranted,
            listenerDownLong = access && health.disconnectedLong(System.currentTimeMillis()),
            batteryExempt = SystemChecks.isIgnoringBatteryOptimizations(this),
            fineLocation = sensors.hasFineLocation,
            bluetooth = sensors.hasBluetooth,
            calendar = runCatching { sensors.hasCalendar }.getOrDefault(false),
            locationOn = sensors.locationOn,
        )
    }

    private fun banners(
        update: UpdateState,
        settings: EnvSettings,
        s: SystemState,
        safeMode: Boolean,
        dbReset: Boolean,
        dbDown: Boolean,
        rules: List<Rule>,
    ): List<HomeBanner> = buildList {
        if (safeMode) {
            add(HomeBanner("Safe mode is on because the app crashed a few times. Cards, modes and the Feed are paused. Tap to turn everything back on.", urgent = true) {
                container.safeMode.set(false)
                container.modes.refreshSoon()
            })
        }
        if (dbDown) {
            add(HomeBanner("Storage for the Feed and To-do can't open right now. Your apps still work. Tap for details.", urgent = true) { screen = Screen.Developer })
        } else if (dbReset) {
            add(HomeBanner("The Feed's storage couldn't open, so it was reset. Your apps and settings are fine; old Feed items, to-dos and modes were cleared.", urgent = false, onDismiss = { container.dbHolder.acknowledgeReset() }) {
                container.dbHolder.acknowledgeReset()
            })
        }
        if (!s.isDefaultHome) {
            add(HomeBanner("Not your default Home yet, so swiping home goes to One UI Home. Tap to fix.", urgent = false) { requestDefaultHome() })
        }
        when {
            !s.notificationAccess && s.everGranted ->
                add(HomeBanner("Notification access is off, so the Feed stopped updating. Tap to fix.", urgent = true) { screen = Screen.Setup })
            !s.notificationAccess ->
                add(HomeBanner("Turn on notification access so the Feed can fill in. Tap to set up.", urgent = false) { screen = Screen.Setup })
            s.listenerDownLong ->
                add(HomeBanner("The Feed stopped listening. Tap to restart it.", urgent = true) {
                    runCatching { NotificationListenerService.requestRebind(EnvNotificationListener.componentName(this@MainActivity)) }
                    refreshSystem()
                })
        }
        if (s.notificationAccess && !s.batteryExempt && !batteryBannerDismissed) {
            add(
                HomeBanner(
                    "Samsung may put Phone Env to sleep, and then the Feed misses things. Tap to allow it to run.",
                    urgent = false,
                    onDismiss = {
                        bannerPrefs.edit { putBoolean("battery_dismissed", true) }
                        batteryBannerDismissed = true
                    },
                ) { startSafely(SystemChecks.batteryExemptionIntent(this@MainActivity), SystemChecks.appInfoIntent(this@MainActivity)) },
            )
        }
        settings.takeoverOffReason?.let { reason ->
            add(HomeBanner("Take over the shade turned itself off ($reason). Tap to review.", urgent = false) {
                container.settings.update { it.copy(takeoverOffReason = null) }
                screen = Screen.FeedSettings
            })
        }
        modeFixIts(s, rules, safeMode)?.let { add(it) }
        update.homeBanner()?.let { text -> add(HomeBanner(text, urgent = false) { installIfAvailable(update) }) }
    }

    /** One banner when a mode rule you turned on can't work yet (missing permission or location off). */
    private fun modeFixIts(s: SystemState, rules: List<Rule>, safeMode: Boolean): HomeBanner? {
        if (safeMode) return null
        val types = rules.filter { it.enabled }.map { it.type }.toSet()
        val needsLocation = RuleType.Wifi in types || RuleType.Location in types
        val missing = buildList {
            if (needsLocation && !s.fineLocation) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (RuleType.Bluetooth in types && !s.bluetooth) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (RuleType.Calendar in types && !s.calendar) add(Manifest.permission.READ_CALENDAR)
        }
        if (missing.isNotEmpty()) {
            val what = buildList {
                if (needsLocation && !s.fineLocation) add("precise location (for Wi-Fi and place rules)")
                if (RuleType.Bluetooth in types && !s.bluetooth) add("nearby devices (for Bluetooth rules)")
                if (RuleType.Calendar in types && !s.calendar) add("calendar (for class rules)")
            }.joinToString(", ")
            return HomeBanner("Your modes need $what. Tap to allow.", urgent = false) {
                runCatching { permissionLauncher.launch(missing.toTypedArray()) }
            }
        }
        if (needsLocation && !s.locationOn) {
            return HomeBanner("Location is off, so Wi-Fi and place mode rules can't match. Tap to turn it on.", urgent = false) {
                startSafely(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
        }
        return null
    }

    companion object {
        const val EXTRA_SCREEN = "dev.landen.env.SCREEN"
        const val SCREEN_SETUP = "setup"
        const val SCREEN_DISMISSED = "dismissed"
        const val SCREEN_FEED = "feed"
        const val SCREEN_REVIEW = "review"
    }

    private fun requestDefaultHome() {
        val req = SystemChecks.requestDefaultHomeIntent(this)
        if (req != null) runCatching { homeRoleLauncher.launch(req) }.onFailure { startSafely(SystemChecks.homeSettingsIntent()) }
        else startSafely(SystemChecks.homeSettingsIntent())
    }

    private fun launch(key: String) {
        container.apps.launch(key)
    }

    private fun installIfAvailable(update: UpdateState) {
        if (update is UpdateState.Available) container.updates.install(update.release)
    }

    /** Escape hatch: Android's "Default Home app" picker. */
    private fun openHomeAppSettings() {
        settingsOpen = false
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}

/** Sheets slide up a little and fade in over the plane, and back down when they close. */
private fun sheetTransition(from: Screen?, to: Screen?): ContentTransform {
    val duration = 220
    val spec = tween<androidx.compose.ui.unit.IntOffset>(duration)
    return when {
        from == null -> slideInVertically(spec) { it / 8 } + fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))
        to == null -> fadeIn(tween(duration)) togetherWith slideOutVertically(spec) { it / 8 } + fadeOut(tween(duration))
        else -> fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))
    }
}
