package dev.landen.env

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.landen.env.alarms.AlarmsRoom
import dev.landen.env.alarms.ring.RingService
import dev.landen.env.cards.Schedules
import dev.landen.env.core.EnvSettings
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.core.ui.LocalHapticsOn
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.core.ui.rememberPermissionAsk
import dev.landen.env.feed.DismissedScreen
import dev.landen.env.feed.FeedScreen
import dev.landen.env.feed.FeedViewModel
import dev.landen.env.feedback.FeedbackScreen
import dev.landen.env.home.HomeBanner
import dev.landen.env.home.HomeBanners
import dev.landen.env.home.HomeCards
import dev.landen.env.home.HomePanel
import dev.landen.env.home.HomeScreen
import dev.landen.env.home.HomeViewModel
import dev.landen.env.home.LocalIconCache
import dev.landen.env.home.MusicPanel
import dev.landen.env.home.PhoneSetup
import dev.landen.env.home.SearchScreen
import dev.landen.env.home.SearchShortcut
import dev.landen.env.home.TinyWeather
import dev.landen.env.home.WeatherPanel
import dev.landen.env.looks.FieldStyle
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.looks.PictureScreen
import dev.landen.env.looks.WithPicture
import dev.landen.env.looks.picture
import dev.landen.env.looks.rememberHomePhoto
import dev.landen.env.looks.rememberScreenPicture
import dev.landen.env.looks.throughToWallpaper
import dev.landen.env.modes.ActiveMode
import dev.landen.env.modes.HomeCard
import dev.landen.env.modes.ModePickerSheet
import dev.landen.env.modes.StarterModes
import dev.landen.env.plane.Field
import dev.landen.env.plane.HomePlane
import dev.landen.env.plane.PlaneCamera
import dev.landen.env.plane.PlaneMap
import dev.landen.env.plane.Room
import dev.landen.env.plane.RoomLayout
import dev.landen.env.plane.rememberPlaneCamera
import dev.landen.env.ideas.IdeasRepository
import dev.landen.env.review.ReviewScreen
import dev.landen.env.rooms.AppsRoom
import dev.landen.env.rooms.NotesRoom
import dev.landen.env.rooms.PlansRoom
import dev.landen.env.rooms.PlansSide
import dev.landen.env.rooms.Widgets
import dev.landen.env.settings.LearnedScreen
import dev.landen.env.settings.SettingsActivity
import dev.landen.env.settings.SettingsPage
import dev.landen.env.settings.SystemChecks
import dev.landen.env.settings.startSafely
import dev.landen.env.status.Used
import dev.landen.env.tasks.TasksSync
import dev.landen.env.todo.TodoScreen
import dev.landen.env.todo.TodoSyncNote
import dev.landen.env.todo.TodoViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Home and its rooms. It's the HOME activity, so pressing Home always lands here.
 * Back on Home does nothing; back anywhere else goes up one level. Settings are their own app
 * ([SettingsActivity]).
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
    private var modePickerOpen by mutableStateOf(false)
    /** The room the camera last came to rest in, so each visit counts once. */
    private var inRoom = Room.Home
    /** The screen you were on when you opened Feedback, saved with each note. */
    private var feedbackFrom by mutableStateOf(Screen.Home)
    private var phone by mutableStateOf(PhoneSetup())
    /** Goes up on a Home press, so the camera flies back even if `screen` already says Home. */
    private var flyHome by mutableIntStateOf(0)
    /** Music or weather opened up on Home. */
    private var panel by mutableStateOf<HomePanel?>(null)
    /** Which half of Plans shows. */
    private var plans by mutableStateOf(PlansSide.Todo)

    private val homeRoleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshPhone() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        openFromIntent(intent)

        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val active by container.modes.active.collectAsStateWithLifecycle()
            // The app list reads itself when Home first asks for it, so only a change here needs another look.
            LaunchedEffect(Unit) { snapshotFlow { settings.showPrivateSpace }.drop(1).collect { container.apps.refresh() } }
            EnvTheme(accent = if (settings.modeTint) Color(active.mode.accent) else null) {
                CompositionLocalProvider(LocalIconCache provides container.icons, LocalHapticsOn provides settings.haptics) {
                    Rooms(settings, active)
                    Sheets()
                    if (modePickerOpen) {
                        ModePickerSheet(
                            container = container,
                            onDismiss = { modePickerOpen = false },
                            onEditModes = {
                                modePickerOpen = false
                                openSettings(SettingsPage.Modes)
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
            container.uses.begin()
            // Alarms were already planned at the last change or restart; this only matters if something dropped them.
            withContext(Dispatchers.IO) { runCatching { RingService.follow(applicationContext, container.alarms.now { at, zone -> plan(at, zone) }) } }
            runCatching { if (container.tasksSync.isOn) TasksSync.schedule(applicationContext) }
        }

        // Modes: checked when Home comes up and once a minute while it's on screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    withContext(Dispatchers.Default) { runCatching { container.modes.evaluate() } }
                    delay(60_000)
                }
            }
        }
    }

    /** The plane: the camera, Back, and what's in each room. */
    @Composable
    private fun Rooms(settings: EnvSettings, active: ActiveMode) {
        val looks by container.looks.looks.collectAsStateWithLifecycle()
        val look = looks[ModeLooksStore.BACKGROUND] ?: ModeLook()
        // Goes up each time you float back to Home: its bubbles drift into place, and an album moves on.
        var arrivals by remember { mutableIntStateOf(0) }

        val layout = remember(settings.roomLayout) { RoomLayout.decode(settings.roomLayout) }
        val camera = rememberPlaneCamera(layout = layout)
        camera.onLayoutChange = { next -> container.settings.update { it.copy(roomLayout = next.encode()) } }
        val haptics = rememberHaptics()
        camera.onHalfway = { haptics.tick() }
        val fieldStyle = remember(active.mode.name) { FieldStyle.forMode(active.mode.name) }
        camera.stiffness = fieldStyle.stiffness
        camera.onSettle = { room ->
            if (room != inRoom) Used.of(room)?.let(container.uses::add)
            inRoom = room
            // The camera committed to a room (a drag, Back, or a fly-to). Sheets stay as they are.
            if (screen.room != null) {
                if (room == Room.Feedback && screen != Screen.Feedback) feedbackFrom = screen
                screen = Screen.of(room)
            }
            if (room == Room.Home) arrivals++
            // To-do and Home pull Google Tasks (at most every 5 minutes, only when connected).
            if (room == Room.Todo || room == Room.Home) container.tasksSync.refresh()
        }
        // A card, a notification or a sheet's Back moves the camera to that room.
        val target = screen.room
        LaunchedEffect(target) { if (target != null && target != camera.settled) camera.flyTo(target) }
        LaunchedEffect(flyHome) { if (flyHome > 0) camera.flyTo(Room.Home) }
        // An album set to "each visit" moves on once you're there, not while Home is still floating in.
        LaunchedEffect(arrivals) {
            if (arrivals > 0) {
                snapshotFlow { camera.moving }.first { !it }
                container.looks.shown.next()
            }
        }
        RoomBack(camera)
        // Rooms that show your phone's wallpaper get a window onto it, like Home.
        val screens by container.looks.screens.collectAsStateWithLifecycle()
        val windows = remember(screens, looks) {
            PictureScreen.entries.filter { s -> s.room != null && screens.source(s)?.let { !(looks[it] ?: ModeLook()).showsPicture } == true }.mapNotNull { it.room }.toSet()
        }

        HomePlane(
            camera = camera,
            accent = Color(active.mode.accent),
            background = { Field(camera, look = look, accent = Color(active.mode.accent), style = fieldStyle, windows = windows) },
            picture = { room -> PictureScreen.of(room)?.let { rememberScreenPicture(container.looks, it) } },
            onEditRooms = {
                camera.closeOverview()
                openSettings(SettingsPage.Rooms)
            },
        ) { room ->
            val home = { screen = Screen.Home }
            when (room) {
                Room.Home -> HomeRoom(settings, active, look, arrivals)
                Room.Search -> SearchRoom(settings, visible = camera.settled == Room.Search && screen == Screen.Search)
                Room.Feed -> FeedRoom(home)
                Room.Todo -> {
                    val tasks by container.tasksSync.state.collectAsStateWithLifecycle()
                    PlansRoom(container, side = plans, onSide = { plans = it }, onOpenSettings = { openSettings(SettingsPage.Calendar) }) { header ->
                        TodoScreen(
                            viewModel = todoViewModel,
                            onClose = home,
                            onOpenFeedback = { openFeedback(Screen.Todo) },
                            syncNote = TodoSyncNote.of(tasks, System.currentTimeMillis()),
                            onSyncNow = { container.tasksSync.refresh(0) },
                            header = header,
                        )
                    }
                }
                Room.Feedback -> FeedbackScreen(container, fromScreen = feedbackFrom.title, onBack = home)
                Room.Review -> ReviewScreen(container, onOpenLearned = { SettingsActivity.open(this, SettingsPage.Learned) }, onBack = {
                    screen = Screen.of(PlaneMap.backTarget(Room.Review, camera.cameFrom) ?: Room.Home)
                })
                Room.Notes -> NotesRoom(container, active = screen == Screen.Notes && !camera.overviewOn)
                Room.Apps -> AppsRoom(container)
                Room.Alarms -> AlarmsRoom(container.alarms)
            }
        }
    }

    @Composable
    private fun RoomBack(camera: PlaneCamera) {
        // On Home, Back folds back what's opened up, and otherwise does nothing, like a normal launcher.
        BackHandler(enabled = screen == Screen.Home) { panel = null }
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
    }

    @Composable
    private fun HomeRoom(settings: EnvSettings, active: ActiveMode, look: ModeLook, arrivals: Int) {
        val state by viewModel.state.collectAsStateWithLifecycle()
        val safeMode by container.safeMode.on.collectAsStateWithLifecycle()
        val reviewCount by remember { container.ideas.observeReviewCount().catch { emit(0) } }.collectAsStateWithLifecycle(0)
        val lastAuto by remember { container.ideas.observeLastAutoAdded().catch { emit(null) } }.collectAsStateWithLifecycle(null)
        val playing by container.music.state.collectAsStateWithLifecycle()
        // The music stopped, or safe mode came on: the panel has nothing to show.
        val nothingToShow = safeMode || panel == HomePanel.Music && playing == null
        LaunchedEffect(nothingToShow) { if (nothingToShow) panel = null }
        var hiddenAuto by rememberSaveable { mutableLongStateOf(-1L) }

        HomeScreen(
            state = state,
            banners = banners(settings, safeMode),
            cards = {
                // Safe mode: plain Home, no cards.
                if (!safeMode) {
                    HomeCards(
                        container = container,
                        onOpenMusic = { panel = HomePanel.Music; container.uses.add(Used.Music) },
                        onAllowCalendar = { openSettings(SettingsPage.Calendar) },
                        order = active.mode.cards,
                        onOpenTodo = ::openTodo,
                    )
                }
            },
            weather = {
                if (!safeMode && HomeCard.Weather in active.mode.cards) {
                    TinyWeather(
                        container = container,
                        askForCity = active.mode.name == StarterModes.MORNING,
                        onOpen = {
                            if (panel != HomePanel.Weather) container.uses.add(Used.Weather)
                            panel = if (panel == HomePanel.Weather) null else HomePanel.Weather
                        },
                        onSetUp = { openSettings(SettingsPage.Weather) },
                    )
                }
            },
            panel = panel,
            panelContent = { opened ->
                when (opened) {
                    HomePanel.Music -> MusicPanel(container, onCollapse = { panel = null })
                    HomePanel.Weather -> WeatherPanel(container, onSetUp = { openSettings(SettingsPage.Weather) }, onCollapse = { panel = null })
                }
            },
            onOpenSearch = { screen = Screen.Search },
            onOpenSettings = { openSettings() },
            onLaunch = { key -> container.apps.launch(key) },
            onTogglePin = viewModel::togglePin,
            onAppInfo = container.apps::openAppInfo,
            mode = active,
            onOpenModePicker = { modePickerOpen = true },
            look = look,
            photo = rememberHomePhoto(container.looks),
            arrivals = arrivals,
            reviewCount = reviewCount,
            onOpenReview = { screen = Screen.Review },
            autoAdded = lastAuto?.takeIf { it.id != hiddenAuto }?.let { "Added ${it.title} to ${it.calendar}" },
            onUndoAutoAdded = {
                val id = lastAuto?.id
                if (id != null) lifecycleScope.launch {
                    val why = container.ideas.undo(id)
                    Toast.makeText(this@MainActivity, why ?: "Removed. It's back in Review.", Toast.LENGTH_SHORT).show()
                }
            },
            onHideAutoAdded = { hiddenAuto = lastAuto?.id ?: -1L },
        )
    }

    @Composable
    private fun banners(settings: EnvSettings, safeMode: Boolean): List<HomeBanner> {
        val update by container.updates.state.collectAsStateWithLifecycle()
        val dbReset by container.dbHolder.wasReset.collectAsStateWithLifecycle()
        val dbDown by container.dbHolder.unavailable.collectAsStateWithLifecycle()
        val rules by remember { container.modeRepository.observeRules().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
        val ask = rememberPermissionAsk {
            refreshPhone()
            container.modes.refreshSoon()
        }
        val banners = remember(ask) { HomeBanners(this, container, askPermissions = ask, makeDefaultHome = ::requestDefaultHome, recheck = ::refreshPhone) }
        return banners.list(update, settings.takeoverOffReason, phone, safeMode, dbReset, dbDown, rules)
    }

    @Composable
    private fun SearchRoom(settings: EnvSettings, visible: Boolean) {
        val state by viewModel.state.collectAsStateWithLifecycle()
        val privateSpace by container.apps.privateSpace.collectAsStateWithLifecycle()
        SearchScreen(
            state = state,
            onQueryChange = viewModel::setQuery,
            onLaunch = { key ->
                container.apps.launch(key)
                screen = Screen.Home
            },
            onTogglePin = viewModel::togglePin,
            onAppInfo = container.apps::openAppInfo,
            onShortcut = ::onSearchShortcut,
            privateLocked = privateSpace.exists && privateSpace.locked && settings.showPrivateSpace,
            active = visible,
        )
    }

    @Composable
    private fun FeedRoom(onClose: () -> Unit) {
        val gmail by container.gmail.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { container.gmail.refresh() }
        FeedScreen(
            viewModel = feedViewModel,
            onClose = onClose,
            onOpenDismissed = { screen = Screen.Dismissed },
            onOpenLearned = { screen = Screen.Learned },
            onOpenAccessSettings = { openSettings(SettingsPage.Setup) },
            gmail = gmail,
            onFixGmail = { openSettings(SettingsPage.Gmail) },
        )
    }

    /** Recently dismissed and What I've learned, over whatever room you're in. */
    @Composable
    private fun Sheets() {
        val back = { screen = Screen.Feed }
        BackHandler(enabled = screen.room == null, onBack = back)
        AnimatedContent(
            targetState = screen.takeIf { it.room == null },
            transitionSpec = { sheetTransition(opening = targetState != null) },
            label = "sheets",
        ) { current ->
            if (current != null) {
                // Touches stop at the sheet, so a drag here never moves the camera underneath.
                // They belong to the Feed, so they have its picture.
                val picture = rememberScreenPicture(container.looks, PictureScreen.Feed)
                Box(Modifier.fillMaxSize().throughToWallpaper(picture).picture(picture).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
                    WithPicture(picture) {
                        if (current == Screen.Dismissed) DismissedScreen(container, onBack = back) else LearnedScreen(container, onBack = back)
                    }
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
            panel = null
            modePickerOpen = false
        }
        openFromIntent(intent)
    }

    /** Settings, the pulled-down Feed and notifications can send you to a screen here. */
    private fun openFromIntent(intent: Intent?) {
        val asked = intent?.getStringExtra(EXTRA_SCREEN) ?: return
        intent.removeExtra(EXTRA_SCREEN)
        modePickerOpen = false
        when (asked) {
            SCREEN_FEED -> screen = Screen.Feed
            SCREEN_REVIEW -> screen = Screen.Review
            SCREEN_DISMISSED -> screen = Screen.Dismissed
            SCREEN_LEARNED -> screen = Screen.Learned
            SCREEN_FEEDBACK -> openFeedback(Screen.Home)
            SCREEN_ALARMS -> openAlarms()
        }
    }

    private fun openSettings(page: SettingsPage = SettingsPage.Main) = SettingsActivity.open(this, page)

    private fun openTodo() {
        plans = PlansSide.Todo
        screen = Screen.Todo
    }

    /** The Alarms bubble. Taken off the map, it comes back when something asks for it. */
    private fun openAlarms() {
        val map = RoomLayout.decode(container.settings.current.roomLayout)
        if (!map.has(Room.Alarms)) map.show(Room.Alarms)?.let { next -> container.settings.update { it.copy(roomLayout = next.encode()) } }
        screen = Screen.Alarms
    }

    private fun openFeedback(from: Screen) {
        feedbackFrom = from
        screen = Screen.Feedback
    }

    private fun onSearchShortcut(shortcut: SearchShortcut) {
        when (shortcut) {
            SearchShortcut.OpenSettings -> openSettings()
            SearchShortcut.OpenModes -> openSettings(SettingsPage.Modes)
            SearchShortcut.OpenFeedback -> openFeedback(Screen.Search)
            SearchShortcut.OpenAlarms -> openAlarms()
            SearchShortcut.UnlockPrivateSpace -> if (!container.apps.unlockPrivateSpace()) openSettings(SettingsPage.PrivateSpace)
            is SearchShortcut.AddTodo -> {
                container.appScope.launch { runCatching { container.todos.addManual(shortcut.text) } }
                openTodo()
            }
            is SearchShortcut.AddNote -> {
                container.notes.add(shortcut.text)
                if (RoomLayout.decode(container.settings.current.roomLayout).has(Room.Notes)) screen = Screen.Notes
                else Toast.makeText(this, "Saved in Notes", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** A widget's own setup screen (Apps room) reports back here. */
    @Deprecated("AppWidgetHost starts the setup screen with startActivityForResult")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == Widgets.REQUEST_CONFIGURE) container.widgets.onConfigureResult(resultCode == RESULT_OK)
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
        // "Each visit" counts coming back from an app too, and the next photo is there before you are.
        container.looks.shown.next()
    }

    override fun onResume() {
        super.onResume()
        // Home on screen is when Android lets the twist and shake service start.
        runCatching { container.twist.sync() }
        container.updates.checkIfDue() // runs in the background after a delay
        refreshPhone()
        runCatching { container.systemLook.refresh() }
        if (screen == Screen.Feed) feedViewModel.refreshAccess()
        // Cards waiting on the on-phone model get read while you look (nothing happens without one).
        runCatching { if (container.settings.current.modelOn) container.modelRunner.wakeIfWaiting() }
        container.appScope.launch(Dispatchers.IO) {
            runCatching {
                container.ideas.readAgain()
                val reads = container.settings.current.modelOn && container.modelStore.isReady
                container.ideas.showUnchecked(olderThan = if (reads) IdeasRepository.AI_WAIT else 0L)
            }
        }
        container.appScope.launch {
            runCatching { if (container.weather.isConfigured()) container.weather.refresh() }
        }
    }

    private fun refreshPhone() {
        val access = SystemChecks.hasNotificationAccess(this)
        val health = container.health
        if (access && !health.everGranted) health.everGranted = true
        if (!access && health.everGranted) {
            // Access was turned off: the raw log is debug data, so don't keep it around.
            container.appScope.launch { runCatching { container.feedRepository.purgeRawLog() } }
        }
        phone = PhoneSetup.read(this, container)
    }

    private fun requestDefaultHome() {
        val request = SystemChecks.requestDefaultHomeIntent(this)
        if (request != null) runCatching { homeRoleLauncher.launch(request) }.onFailure { startSafely(SystemChecks.homeSettingsIntent()) }
        else startSafely(SystemChecks.homeSettingsIntent())
    }

    companion object {
        const val EXTRA_SCREEN = "dev.landen.env.SCREEN"
        const val SCREEN_DISMISSED = "dismissed"
        const val SCREEN_LEARNED = "learned"
        const val SCREEN_FEED = "feed"
        const val SCREEN_REVIEW = "review"
        const val SCREEN_FEEDBACK = "feedback"
        const val SCREEN_ALARMS = "alarms"
    }
}

/** Sheets slide up a little and fade in over the plane, and back down when they close. */
private fun sheetTransition(opening: Boolean): ContentTransform {
    val fade = tween<Float>(220)
    val slide = tween<IntOffset>(220)
    return if (opening) slideInVertically(slide) { it / 8 } + fadeIn(fade) togetherWith fadeOut(fade)
    else fadeIn(fade) togetherWith slideOutVertically(slide) { it / 8 } + fadeOut(fade)
}
