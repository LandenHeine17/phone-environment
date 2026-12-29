package dev.landen.env.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.AtomicFile
import android.util.Log
import dev.landen.env.alarms.ring.AlarmNotes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.time.ZoneId

/**
 * Your alarms, in one small file. Two processes use it: Home (where you set them) and ":alarm" (where they
 * ring, so nothing that goes wrong on Home can stop one). Every change locks the file, reads it, writes it
 * back whole, tells Android when to wake us, and tells the other process.
 *
 * The file is in the phone's "device protected" storage: after a restart it can be read before you've
 * unlocked the phone, which is when an alarm still has to ring. There's nothing private in it: times,
 * names, settings, and only a fingerprint of a scanned code.
 */
class AlarmStore private constructor(context: Context) {
    private val app: Context = context.applicationContext ?: context
    private val safe: Context = if (app.isDeviceProtectedStorage) app else app.createDeviceProtectedStorageContext()
    private val dir = File(safe.filesDir, "alarms").apply { mkdirs() }
    private val file = AtomicFile(File(dir, "alarms.json"))
    /** The one before, in case the newest can't be read. */
    private val spare = File(dir, "alarms-before.json")
    private val lock = File(dir, "lock")

    private val _book = MutableStateFlow(read())
    val book: StateFlow<AlarmBook> = _book.asStateFlow()

    /** Copied sounds live here, so they play even before the first unlock and after the original is gone. */
    val sounds: File get() = File(dir, "sounds").apply { mkdirs() }

    fun change(block: (AlarmBook) -> AlarmBook): AlarmBook = synchronized(this) {
        val (old, next) = locked {
            val old = read()
            val next = block(old)
            if (next != old) write(next)
            old to next
        }
        _book.value = next
        // Asked again even when nothing changed: Android forgets alarms when it restarts, and asking twice does nothing.
        AlarmScheduler.sync(app, old, next)
        if (next.naps != old.naps || next.missed != old.missed) AlarmNotes.update(app, next)
        if (next != old) runCatching { app.sendBroadcast(Intent(CHANGED).setPackage(app.packageName).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)) }
        next
    }

    /** Change that needs to know what time it is. */
    fun now(block: AlarmBook.(Long, ZoneId) -> AlarmBook): AlarmBook = change { it.block(System.currentTimeMillis(), ZoneId.systemDefault()) }

    fun reload(): AlarmBook = synchronized(this) { locked { read() }.also { _book.value = it } }

    /** Follows changes made by the other process. */
    fun follow() {
        runCatching {
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) { reload() }
            }, IntentFilter(CHANGED), Context.RECEIVER_NOT_EXPORTED)
        }
    }

    private fun <T> locked(block: () -> T): T {
        val f = runCatching { RandomAccessFile(lock, "rw") }.getOrNull() ?: return block()
        return f.use { r ->
            val held = runCatching { r.channel.lock() }.getOrNull()
            try { block() } finally { runCatching { held?.release() } }
        }
    }

    private fun read(): AlarmBook {
        val newest = runCatching { AlarmBook.fromJson(JSONObject(String(file.readFully()))) }
        newest.getOrNull()?.let { return it }
        if (!file.baseFile.exists() && !spare.exists()) return AlarmBook()
        Log.w(TAG, "alarms couldn't be read (${newest.exceptionOrNull()?.javaClass?.simpleName}), using the copy from before")
        return runCatching { AlarmBook.fromJson(JSONObject(spare.readText())) }.getOrDefault(AlarmBook())
    }

    private fun write(b: AlarmBook) {
        val bytes = b.toJson().toString().toByteArray()
        runCatching { if (file.baseFile.exists()) file.baseFile.copyTo(spare, overwrite = true) }
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    companion object {
        private const val TAG = "EnvAlarms"
        const val CHANGED = "dev.landen.env.alarms.CHANGED"
        @Volatile private var one: AlarmStore? = null

        fun get(context: Context): AlarmStore = one ?: synchronized(this) { one ?: AlarmStore(context).also { one = it; it.follow() } }

        /** Tests start with a fresh one. */
        internal fun forget() { one = null }
    }
}
