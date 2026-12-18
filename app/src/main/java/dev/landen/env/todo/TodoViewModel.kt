package dev.landen.env.todo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.landen.env.core.AppContainer
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.data.FeedMessageEntity
import dev.landen.env.data.TodoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class TodoUiState(
    val loaded: Boolean = false,
    val error: String? = null,
    val suggested: List<TodoEntity> = emptyList(),
    val active: List<TodoEntity> = emptyList(),
    val done: List<TodoEntity> = emptyList(),
    val showDone: Boolean = false,
    val appLabels: Map<String, String> = emptyMap(),
    val paused: Boolean = false,
)

/** Where a to-do came from: the Feed row and its latest messages (nothing for quiet apps). */
data class TodoSource(val item: FeedItemEntity?, val messages: List<FeedMessageEntity>, val quiet: Boolean)

class TodoViewModel(private val c: AppContainer) : ViewModel() {

    private val showDone = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)

    private val all = c.todos.observeAll()
        .catch { e ->
            error.value = "Couldn't open the to-do storage (${e.javaClass.simpleName}). Home still works."
            emit(emptyList())
        }

    val state: StateFlow<TodoUiState> = combine(all, showDone, error, c.safeMode.on, c.apps.apps) { list, sd, err, paused, apps ->
        TodoUiState(
            loaded = true,
            error = err,
            suggested = list.filter { it.status == TodoRepository.STATUS_SUGGESTED },
            active = list.filter { it.status == TodoRepository.STATUS_ACTIVE },
            done = list.filter { it.status == TodoRepository.STATUS_DONE }.sortedByDescending { it.doneAt ?: 0 }.take(30),
            showDone = sd,
            appLabels = apps.associate { it.packageName to it.label },
            paused = paused,
        )
    }.onStart { emit(TodoUiState()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodoUiState())

    private val _source = MutableStateFlow<TodoSource?>(null)
    val source: StateFlow<TodoSource?> = _source

    fun add(text: String) = io { c.todos.addManual(text) }
    fun accept(t: TodoEntity) = io { c.todos.accept(t.id) }
    fun dismiss(t: TodoEntity) = io { c.todos.dismissSuggestion(t.id) }
    fun setDone(t: TodoEntity, done: Boolean) = io { c.todos.setDone(t.id, done) }
    fun delete(t: TodoEntity) = io { c.todos.delete(t.id) }
    fun rename(t: TodoEntity, title: String) = io { c.todos.rename(t.id, title) }
    fun setDate(t: TodoEntity, date: LocalDate?) = io { c.todos.setDueDate(t.id, date) }
    fun toggleDone() = showDone.update { !it }

    fun resumeFromSafeMode() {
        c.safeMode.set(false)
        c.modes.refreshSoon()
    }

    fun loadSource(t: TodoEntity?) {
        _source.value = null
        val id = t?.sourceFeedItemId ?: return
        io {
            val feed = c.database().feed()
            val item = feed.get(id)
            val quiet = item != null && item.packageName in c.settings.current.quietApps
            _source.value = TodoSource(item, if (item == null || quiet) emptyList() else feed.recentMessages(id, 4).reversed(), quiet)
        }
    }

    /** "Open in app": through the notification if it's still around, else the app itself (so Lock Party still sees it). */
    fun openSource(t: TodoEntity) {
        val item = _source.value?.item
        if (item != null && item.packageName !in c.settings.current.quietApps && !item.isSample) {
            c.actions.open(item)
        } else {
            t.sourcePackage?.let { c.launchPackage(it) }
        }
    }

    private fun io(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { block() } }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { TodoViewModel(container) }
        }
    }
}
