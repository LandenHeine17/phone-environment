package dev.landen.env.core

import android.content.Context
import dev.landen.env.BuildConfig
import dev.landen.env.cards.CalendarSource
import dev.landen.env.cards.MusicController
import dev.landen.env.cards.WeatherRepository
import dev.landen.env.data.DbHolder
import dev.landen.env.ideas.CalendarRules
import dev.landen.env.ideas.CalendarWriter
import dev.landen.env.ideas.IdeaSettings
import dev.landen.env.ideas.IdeasRepository
import dev.landen.env.ideas.model.ModelClient
import dev.landen.env.ideas.model.ModelRunner
import dev.landen.env.ideas.model.ModelStore
import dev.landen.env.extras.KeepDark
import dev.landen.env.extras.SystemLook
import dev.landen.env.feedback.FeedbackStore
import dev.landen.env.feedback.GitHubSender
import dev.landen.env.gmail.GmailClient
import dev.landen.env.handle.EdgeHandle
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.data.EnvDatabase
import dev.landen.env.modes.ModeAlarm
import dev.landen.env.modes.ModeController
import dev.landen.env.modes.ModeRepository
import dev.landen.env.modes.ModeSensors
import dev.landen.env.todo.TodoRepository
import dev.landen.env.home.IconCache
import dev.landen.env.home.LauncherAppRepository
import dev.landen.env.home.PinStore
import dev.landen.env.notifications.CodeStore
import dev.landen.env.notifications.EnvNotificationListener
import dev.landen.env.notifications.FeedRepository
import dev.landen.env.notifications.LiveNotifications
import dev.landen.env.notifications.NotificationActions
import dev.landen.env.notifications.NotificationExtractor
import dev.landen.env.notifications.PanelHider
import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Everything the app shares, wired by hand. Everything is lazy: Home's startup path builds the
 * app list, pins and the cached mode only. The database opens (off the main thread, through
 * [DbHolder]) the first time the Feed, To-do, modes or the listener need it, so Home opens even if
 * the database is broken.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Lives as long as the process. SupervisorJob so one failure doesn't cancel the rest. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Notifications are saved one at a time, in order. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val ingestScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    val apps: LauncherAppRepository by lazy {
        LauncherAppRepository(appContext, appScope) { settings.current.showPrivateSpace }.also { it.start() }
    }

    val icons: IconCache by lazy {
        val sizePx = (appContext.resources.displayMetrics.density * 48).toInt()
        IconCache(apps, sizePx).also { cache -> apps.onAppsChanged = { cache.clear() } }
    }

    val pins: PinStore by lazy { PinStore(appContext) }

    val updates: UpdateManager by lazy { UpdateManager(appContext, appScope) }

    // --- Feedback, looks and the optional extras. None of these touch the database. ---

    val feedback: FeedbackStore by lazy { FeedbackStore(appContext, appScope) }
    val github: GitHubSender by lazy { GitHubSender(appContext, BuildConfig.UPDATE_REPO) }
    /** Your notes, and the way from them into Google Keep. */
    val notes: dev.landen.env.rooms.NotesStore by lazy { dev.landen.env.rooms.NotesStore(appContext) }
    val keep: dev.landen.env.rooms.Keep by lazy { dev.landen.env.rooms.Keep(appContext) }
    /** Your alarms. They ring in a process of their own (":alarm"), which shares this file. */
    val alarms: dev.landen.env.alarms.AlarmStore by lazy { dev.landen.env.alarms.AlarmStore.get(appContext) }
    val looks: ModeLooksStore by lazy {
        ModeLooksStore(appContext).also { l -> l.pickedForHome = { immich.ready(dev.landen.env.immich.Place.Home) } }
    }

    /** An album on your Immich server, and which of its photos show on Home and on the lock screen. */
    val immich: dev.landen.env.immich.ImmichPhotos by lazy {
        dev.landen.env.immich.ImmichPhotos(appContext, looks, appScope).also { i ->
            i.onChanged = { looks.photosChanged(); lockScreen.photosChanged() }
        }
    }
    val lockScreen: dev.landen.env.immich.LockScreen by lazy { dev.landen.env.immich.LockScreen(appContext, immich, looks, safeMode, appScope) }
    /** Gray screen, quiet status bar, faster animations (after the laptop command). */
    val systemLook: SystemLook by lazy { SystemLook(appContext) }

    /** Turns the phone dark again when something turns it light (same laptop command). */
    val keepDark: KeepDark by lazy {
        KeepDark(appContext, appScope, mayChange = { systemLook.allowed.value && !safeMode.isOn }, modeName = { modes.active.value.mode.name })
    }

    /** Puts the phone the way the current mode wants it, right now. */
    fun applySystemLook() = systemLook.apply(looks.get(modes.active.value.mode.id), safeMode.isOn)

    /** Keeps it that way: any change of mode, look, safe mode or the permission is followed. */
    fun followSystemLook() {
        appScope.launch(Dispatchers.IO) {
            combine(modes.active, looks.looks, safeMode.on, systemLook.fastAnimations, systemLook.allowed) { a, l, safe, fast, ok ->
                listOf(a.mode.id, l[a.mode.id], safe, fast, ok)
            }.distinctUntilChanged().collect { applySystemLook() }
        }
        keepDark.start()
        appScope.launch {
            // Also after the laptop command and when safe mode ends: the phone may be light by then.
            combine(modes.active, safeMode.on, systemLook.allowed) { a, safe, ok -> listOf(a.mode.id, safe, ok) }
                .distinctUntilChanged().drop(1).collect { keepDark.modeChanged() }
        }
    }
    val edgeHandle: EdgeHandle by lazy { EdgeHandle(appContext, settings, safeMode, appScope) }
    /** Your contacts with phone numbers, read when a shake command needs them. */
    val people: dev.landen.env.voice.PeopleSource by lazy { dev.landen.env.voice.PeopleSource(appContext) }
    /** Two wrist twists open the voice launcher, two chops the command screen (motion sensors only while the screen is on). */
    val twist: dev.landen.env.voice.TwistWatcher by lazy { dev.landen.env.voice.TwistWatcher(appContext, settings, safeMode, appScope) }
    val gmail: GmailClient by lazy {
        GmailClient(appContext, settings, appScope).also { g ->
            // Each email gets a card like any notification, and feeds calendar ideas too (same rules, same Review; codes are swapped out first).
            g.isKnown = { id -> feedRepository.knowsMail(id) }
            g.onNewMail = { m ->
                if (safeMode.isOn) error("paused")
                val card = feedRepository.ingest(dev.landen.env.gmail.MailCards.captured(m, System.currentTimeMillis()), FeedRepository.MAIL, pinCode = false)
                appScope.launch { runCatching { ideas.consider(mailIdea(m).copy(threadKey = card.threadKey, feedItemId = card.feedItemId)) } }
            }
            g.onUnread = { threads -> feedRepository.mailRead(threads) }
            g.onForget = { feedRepository.forgetMail() }
        }
    }

    private fun mailIdea(m: dev.landen.env.gmail.MailItem): dev.landen.env.ideas.IdeaInput {
        val codes = dev.landen.env.notifications.model.CodeDetector.find(m.subject + "\n" + m.snippet + "\n" + m.body).sortedByDescending { it.length }
        fun clean(t: String) = codes.fold(t) { acc, c -> acc.replace(c, dev.landen.env.notifications.model.CodeDetector.PLACEHOLDER) }
        return dev.landen.env.ideas.IdeaInput(
            packageName = GmailClient.GMAIL_PACKAGE,
            appLabel = "Gmail",
            section = dev.landen.env.notifications.model.Section.Updates,
            sender = m.from,
            title = clean(m.subject),
            text = clean(m.body.ifBlank { m.snippet }),
            postTime = m.time.takeIf { it > 0 } ?: System.currentTimeMillis(),
            isConversation = false,
            hadCode = codes.isNotEmpty(),
        )
    }

    // --- M2/M3: notifications ---

    val settings: SettingsStore by lazy { SettingsStore(appContext) }
    /** How often each part gets used, for Share status. Counts only. */
    val uses: dev.landen.env.status.UseLog by lazy { dev.landen.env.status.UseLog(appContext) }
    val health: ListenerHealth by lazy { ListenerHealth(appContext) }
    // --- Reliability ---
    val problems: ProblemLog by lazy { ProblemLog(appContext) }
    val safeMode: SafeModeStore by lazy { SafeModeStore(appContext) }
    val devFlags: DevFlags by lazy { DevFlags(appContext) }
    val dbHolder: DbHolder by lazy { DbHolder(appContext, problems, devFlags) }

    /** The database, opened (and migrated) off the main thread. Throws [dev.landen.env.data.DbUnavailable] if it can't open. */
    suspend fun database(): EnvDatabase = dbHolder.get()
    val phoneEar: dev.landen.env.voice.PhoneEar by lazy { dev.landen.env.voice.PhoneEar(appContext) }
    val micWay: dev.landen.env.voice.MicWay by lazy { dev.landen.env.voice.MicWay(appContext) }
    val speechLog: dev.landen.env.voice.SpeechLog by lazy { dev.landen.env.voice.SpeechLog(appContext) }
    val extractor: NotificationExtractor by lazy { 
        val launcher = appContext.getSystemService(android.content.pm.LauncherApps::class.java)
        NotificationExtractor(appContext.packageManager) { pkg, user -> launcher.getActivityList(pkg, user).isNotEmpty() }
    }
    val live: LiveNotifications by lazy { LiveNotifications() }
    val codes: CodeStore by lazy { CodeStore(appContext, appScope) }

    /** The running listener, while connected (used to clear originals). */
    @Volatile var listener: EnvNotificationListener? = null

    private val handlers by lazy { Handlers(lockPartyPackage = ::lockPartyPackage) }

    val pipeline: Pipeline by lazy {
        Pipeline(
            handlers,
            denylist = { settings.current.denylist },
            userRules = { settings.current.userRules },
            learned = { settings.current.learnedRules },
            protectedPackage = ::lockPartyPackage,
            hidePromos = { settings.current.hidePromos },
        )
    }

    val feedRepository: FeedRepository by lazy {
        FeedRepository(
            db = ::database,
            pipeline = pipeline,
            codes = codes,
            todos = todos,
            skipTodos = { pkg -> safeMode.isOn || pkg in settings.current.quietApps },
            problems = problems,
            onLearnedHit = { id -> learnedStats.record(id) },
            ideas = { input ->
                ideas.consider(input)
                // A Gmail notification fetches that email's full text through the Gmail API (when connected).
                if (input.packageName == GmailClient.GMAIL_PACKAGE && settings.current.gmailOn) gmail.onGmailNotification()
            },
        ).also { repo -> repo.onCleanup = { now -> ideas.cleanup(now) } }
    }

    /** Keeps "still running" notifications out of Samsung's bar. */
    val panelHider: PanelHider by lazy {
        PanelHider(
            appContext, settings, safeMode, live, pipeline,
            extract = { sbn -> pipeline.prepare(extractor.extract(sbn)) },
            listener = { listener },
            scope = ingestScope,
        )
    }

    // --- Suggestions from messages (Review) ---
    val calendarWriter: CalendarWriter by lazy { CalendarWriter(appContext) }

    fun ideaSettings(): IdeaSettings {
        val s = settings.current
        return IdeaSettings(
            on = s.ideasOn,
            skipApps = s.ideasSkipApps,
            skipChats = s.ideasSkipChats,
            rules = CalendarRules.decode(s.ideasRules),
            autoAdd = s.ideasAutoAdd,
            includeLine = s.ideasIncludeLine,
            lockParty = lockPartyPackage(),
            terms = dev.landen.env.ideas.Repeats.decode(s.ideasTerms),
            quietApps = s.quietApps,
            paused = safeMode.isOn,
            aiFirst = s.modelOn && modelStore.isReady,
        )
    }

    val ideas: IdeasRepository by lazy {
        IdeasRepository(
            db = ::database,
            writer = calendarWriter,
            todos = todos,
            settings = ::ideaSettings,
            onNewIdea = { idea -> if (settings.current.modelOn) modelRunner.wake(idea) },
            onShown = { idea -> dev.landen.env.ideas.TodayNote.maybePost(appContext, idea, settings.current.ideasTodayNote) },
            book = tastes,
            messageText = { idea -> ideaMessage(idea) },
            // Earned from your own Review answers (or an official school/club email); "Always ask" wins.
            trusted = { input ->
                input.sourceKey !in settings.current.ideasAlwaysAsk &&
                    (dev.landen.env.ideas.Decide.official(input) || ideaTrust.isTrusted(input.sourceKey))
            },
        ).also { repo ->
            repo.answered = { idea, status -> dev.landen.env.ideas.TrustRule.count(status)?.let { ideaTrust.record(idea.sourceKey, it) } }
        }
    }
    /** The message an idea came from, read back from the Feed (redacted when it was saved; never stored with the idea). */
    private suspend fun ideaMessage(idea: dev.landen.env.data.CalendarIdeaEntity): String? = ideas.message(idea)?.text

    /** What Review learned from your answers, and what you explained by holding a card. */
    val tastes: dev.landen.env.ideas.TasteStore by lazy { dev.landen.env.ideas.TasteStore(appContext) }

    val ideaTrust: dev.landen.env.ideas.TrustStore by lazy { dev.landen.env.ideas.TrustStore(appContext) }

    // --- The on-phone model ---
    val modelStore: ModelStore by lazy { ModelStore(appContext) }
    val modelClient: ModelClient by lazy { ModelClient(appContext, modelStore) }
    val modelRunner: ModelRunner by lazy { ModelRunner(appContext, ::database, ideas, modelStore, modelClient, ::ideaSettings) }

    /** "Caught N times" for each learned rule. */
    /** The Apps room's widgets (Phone Env is their host). */
    val widgets: dev.landen.env.rooms.Widgets by lazy { dev.landen.env.rooms.Widgets(appContext) }

    val learnedStats: dev.landen.env.notifications.LearnedStats by lazy { dev.landen.env.notifications.LearnedStats(appContext) }

    // --- To-do ---
    val todos: TodoRepository by lazy { TodoRepository(::database).also { it.onChanged = { tasksSync.syncSoon() } } }

    // --- Google Tasks (optional) ---
    val tasksClient: dev.landen.env.tasks.TasksClient by lazy { dev.landen.env.tasks.TasksClient(appContext) }
    val tasksSync: dev.landen.env.tasks.TasksSync by lazy { dev.landen.env.tasks.TasksSync(appContext, ::database, tasksClient, appScope) }

    // --- Modes ---
    private val oneTime by lazy { appContext.getSharedPreferences("env_one_time", android.content.Context.MODE_PRIVATE) }
    private val modeSteps by lazy {
        fun show(room: dev.landen.env.plane.Room) {
            val map = dev.landen.env.plane.RoomLayout.decode(settings.current.roomLayout)
            if (!map.has(room)) map.show(room)?.let { next -> settings.update { it.copy(roomLayout = next.encode()) } }
        }
        dev.landen.env.modes.StartupSteps(oneTime, looks, showNotes = { show(dev.landen.env.plane.Room.Notes) }, showAlarms = { show(dev.landen.env.plane.Room.Alarms) })
    }
    val modeRepository: ModeRepository by lazy {
        ModeRepository(::database, onReady = modeSteps::run)
    }
    val modeSensors: ModeSensors by lazy { ModeSensors(appContext, calendar) { settings.state.value.calendarIds } }
    val modes: ModeController by lazy {
        ModeController(appContext, modeRepository, modeSensors, safeMode, problems, appScope) { at -> ModeAlarm.set(appContext, at) }
            .also { it.onPicked = { uses.add(dev.landen.env.status.Used.ModePicked) } }
    }

    // --- Acting on notifications ---

    val actions: NotificationActions by lazy {
        NotificationActions(appContext, live, launchPackage = ::launchPackage)
    }

    // --- Home cards ---

    val calendar: CalendarSource by lazy { CalendarSource(appContext) }
    val weather: WeatherRepository by lazy { WeatherRepository(appContext, settings) }
    val music: MusicController by lazy {
        MusicController(appContext, EnvNotificationListener.componentName(appContext))
    }

    /**
     * Long-press pin/unpin on Home or Search while the active mode has its own pin list: changes
     * that mode's list. Returns false when the mode uses your main pins.
     */
    suspend fun toggleModePin(key: String): Boolean {
        val mode = modes.active.value.mode
        val list = mode.pinnedApps ?: return false
        if (mode.id <= 0) return false
        val next = if (key in list) list - key else list + key
        modeRepository.saveMode(mode.copy(pinnedApps = next))
        modes.evaluate()
        return true
    }

    /** Lock Party's package: set by hand, or found by its app name. */
    fun lockPartyPackage(): String? {
        settings.current.lockPartyPackage?.let { return it }
        return apps.apps.value.firstOrNull { app ->
            val l = app.label.lowercase().replace(" ", "")
            l.contains("lockparty")
        }?.packageName
    }

    /** Opens an app by package through LauncherApps, so Lock Party still sees it. */
    fun launchPackage(pkg: String): Boolean {
        val entry = apps.apps.value.firstOrNull { it.packageName == pkg && !it.isWorkProfile }
            ?: apps.apps.value.firstOrNull { it.packageName == pkg }
            ?: return false
        return apps.launch(entry.key)
    }
}
