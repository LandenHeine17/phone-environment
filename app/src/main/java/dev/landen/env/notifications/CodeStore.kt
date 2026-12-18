package dev.landen.env.notifications

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Sign-in codes, in memory only, pinned at the top of the Feed for a minute.
 * The digits are never written to the database or the log.
 */
class CodeStore(private val context: Context, private val scope: CoroutineScope) {

    data class ActiveCode(
        val id: Long,
        val appLabel: String,
        val packageName: String,
        /** Null when Android hid the code from us: show "Code from X" + Open instead. */
        val digits: String?,
        val notificationKey: String,
        val postedAt: Long,
    )

    private val _codes = MutableStateFlow<List<ActiveCode>>(emptyList())
    val codes: StateFlow<List<ActiveCode>> = _codes.asStateFlow()
    private var nextId = 1L

    fun add(appLabel: String, packageName: String, digits: String?, key: String, now: Long = System.currentTimeMillis()) {
        val code = ActiveCode(nextId++, appLabel, packageName, digits, key, now)
        _codes.update { list -> (list.filter { it.notificationKey != key } + code).takeLast(3) }
        scope.launch {
            delay(PIN_MS)
            _codes.update { list -> list.filter { it.id != code.id } }
        }
    }

    fun clear() {
        _codes.value = emptyList()
    }

    /** Copies as sensitive (keyboards and clipboard previews hide it) and clears it after a minute. */
    fun copy(code: ActiveCode) {
        val digits = code.digits ?: return
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("Code", digits).apply {
            description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        runCatching { cm.setPrimaryClip(clip) }
        scope.launch {
            delay(PIN_MS)
            runCatching {
                val current = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                if (current == digits) cm.clearPrimaryClip()
            }
        }
    }

    companion object {
        const val PIN_MS = 60_000L
    }
}
