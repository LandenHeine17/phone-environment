package dev.landen.env.tasks

import android.content.Context
import dev.landen.env.google.GoogleAuth
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.landen.env.EnvApp
import dev.landen.env.data.EnvDatabase
import dev.landen.env.data.TodoEntity
import dev.landen.env.todo.TodoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.util.concurrent.TimeUnit

data class TasksState(
    val on: Boolean = false,
    val syncing: Boolean = false,
    /** Last good sync. The To-do room says "Offline copy from …" when it's old or the last try failed. */
    val syncedAt: Long = 0,
    val needsReconnect: Boolean = false,
    val error: String? = null,
)

/**
 * To-do ⇄ your "Phone Env" Google Tasks list. Optional: with it off (or offline) To-do works
 * exactly as before on the phone's own copy. Syncs when you change a to-do (a few seconds later),
 * when To-do or Home opens (at most every 5 minutes), and every 6 hours on Wi-Fi.
 */
class TasksSync(
    context: Context,
    private val db: suspend () -> EnvDatabase,
    private val client: TasksClient,
    private val scope: CoroutineScope,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("env_tasks", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private var soon: Job? = null

    private val _state = MutableStateFlow(TasksState(on = prefs.getBoolean(KEY_ON, false), syncedAt = prefs.getLong(KEY_SYNCED, 0)))
    val state: StateFlow<TasksState> = _state.asStateFlow()

    val isOn: Boolean get() = _state.value.on

    /** After Connect worked in Settings. */
    fun connected(token: String) {
        prefs.edit().putBoolean(KEY_ON, true).apply()
        _state.update { it.copy(on = true, needsReconnect = false, error = null) }
        schedule(app)
        scope.launch { syncWith(token) }
    }

    /** Your to-dos stay on the phone; they just stop being linked to the list. The list itself stays in Google Tasks. */
    fun disconnect() {
        prefs.edit().clear().apply()
        soon?.cancel()
        WorkManager.getInstance(app).cancelUniqueWork(WORK)
        _state.value = TasksState()
        scope.launch { mutex.withLock { db().todos().unlinkAll(); db().todos().purgeDeletedLocal() } }
    }

    /** A to-do changed on the phone: sync in a few seconds (joins quick edits into one sync). */
    fun syncSoon() {
        if (!isOn) return
        soon?.cancel()
        soon = scope.launch { delay(4_000); sync() }
    }

    /** To-do or Home opened. */
    fun refresh(maxAgeMs: Long = 5 * 60_000L) {
        val s = _state.value
        if (!s.on || s.syncing) return
        if (System.currentTimeMillis() - s.syncedAt < maxAgeMs && s.error == null && !s.needsReconnect) return
        scope.launch { sync() }
    }

    /** Silent: never shows Google's sheet. Returns true when it synced. */
    suspend fun sync(): Boolean {
        if (!isOn) return false
        return when (val auth = client.access.authorize()) {
            is GoogleAuth.Token -> syncWith(auth.token)
            is GoogleAuth.NeedsYou -> { _state.update { it.copy(needsReconnect = true, syncing = false) }; false }
            is GoogleAuth.Failed -> { _state.update { it.copy(error = auth.why, syncing = false) }; false }
        }
    }

    private suspend fun syncWith(token: String): Boolean = mutex.withLock {
        _state.update { it.copy(syncing = true) }
        val result = runCatching {
            var listId = prefs.getString(KEY_LIST, null)
            if (listId == null || !client.listExists(token, listId)) {
                listId = client.ensureList(token)
                prefs.edit().putString(KEY_LIST, listId).apply()
                // A new list: nothing is linked to it yet.
                db().todos().unlinkAll()
            }
            val remotes = client.all(token, listId)
            val dao = db().todos()
            val now = System.currentTimeMillis()
            // Pull first, so an edit on your laptop isn't overwritten by an old phone copy.
            TasksMerge.pull(dao.all(), remotes, fullList = true, zone(), now).forEach { step ->
                when (step) {
                    is TasksMerge.Step.Update -> dao.update(step.todo)
                    is TasksMerge.Step.Insert -> dao.insert(step.todo)
                    is TasksMerge.Step.Delete -> dao.delete(step.id)
                }
            }
            push(token, listId)
        }
        result.onSuccess {
            val now = System.currentTimeMillis()
            prefs.edit().putLong(KEY_SYNCED, now).apply()
            _state.update { it.copy(syncing = false, syncedAt = now, error = null, needsReconnect = false) }
        }.onFailure { e ->
            Log.w(TAG, "sync failed: ${e.javaClass.simpleName} ${(e as? TasksHttpError)?.code ?: ""}")
            val why = when ((e as? TasksHttpError)?.code) {
                401 -> null.also { _state.update { s -> s.copy(needsReconnect = true) } }
                403 -> "Google Tasks refused. Check the Google Tasks API is turned on in your Google Cloud project."
                null -> "Couldn't reach Google Tasks."
                else -> "Google Tasks answered ${(e as TasksHttpError).code}. It'll try again later."
            }
            _state.update { it.copy(syncing = false, error = why) }
        }
        result.isSuccess
    }

    private suspend fun push(token: String, listId: String) {
        val dao = db().todos()
        for (t in dao.toPush()) {
            val fresh = dao.get(t.id) ?: continue
            when {
                fresh.deleted -> {
                    fresh.remoteId?.let { client.delete(token, listId, it) }
                    dao.delete(fresh.id)
                }
                fresh.status !in LIVE -> {
                    // Suggestions and dismissed ones stay on the phone.
                    if (fresh.remoteId != null) client.delete(token, listId, fresh.remoteId)
                    dao.update(fresh.copy(remoteId = null, remoteUpdated = null, dirty = false))
                }
                fresh.remoteId == null -> saved(dao.get(fresh.id), client.create(token, listId, TasksMerge.toRemote(fresh, zone())))
                else -> {
                    val r = try {
                        client.patch(token, listId, fresh.remoteId, TasksMerge.toRemote(fresh, zone()))
                    } catch (e: TasksHttpError) {
                        // Deleted on your laptop meanwhile but changed here: it comes back.
                        if (e.code == 404) client.create(token, listId, TasksMerge.toRemote(fresh, zone())) else throw e
                    }
                    saved(dao.get(fresh.id), r)
                }
            }
        }
    }

    /** Marks it synced, unless you changed it again while it was being sent (then the next sync sends that). */
    private suspend fun saved(current: TodoEntity?, r: RemoteTask) {
        current ?: return
        db().todos().update(current.copy(remoteId = r.id, remoteUpdated = r.updated, dirty = false))
    }

    companion object {
        private const val TAG = "EnvTasks"
        private const val KEY_ON = "on"
        private const val KEY_LIST = "list_id"
        private const val KEY_SYNCED = "synced_at"
        private const val WORK = "google-tasks"
        private val LIVE = setOf(TodoRepository.STATUS_ACTIVE, TodoRepository.STATUS_DONE)

        /** Every 6 hours on Wi-Fi (unmetered), so mobile data isn't used in the background. */
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<TasksWorker>(6, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                    .build(),
            )
        }
    }
}

class TasksWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = (applicationContext as EnvApp).container.tasksSync
        if (!sync.isOn) return Result.success()
        sync.sync()
        return Result.success()
    }
}
