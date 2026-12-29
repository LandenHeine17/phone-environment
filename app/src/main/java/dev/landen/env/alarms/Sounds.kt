package dev.landen.env.alarms

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import dev.landen.env.R
import java.io.File

/** What an alarm can sound like: a few made for this app, or any sound of yours, copied in so it can't go missing. */
object Sounds {
    data class BuiltIn(val id: String, val name: String, val raw: Int, val about: String)

    val BUILT_IN = listOf(
        BuiltIn("daybreak", "Daybreak", R.raw.alarm_daybreak, "Bells that climb"),
        BuiltIn("marimba", "Marimba", R.raw.alarm_marimba, "Quick and bright"),
        BuiltIn("chimes", "Chimes", R.raw.alarm_chimes, "Soft, for light sleepers"),
        BuiltIn("digital", "Digital", R.raw.alarm_digital, "The bedside clock"),
        BuiltIn("siren", "Siren", R.raw.alarm_siren, "Hard to sleep through"),
    )
    const val DEFAULT = "daybreak"
    const val OWN = "own:"
    /** Longer or bigger than any alarm sound needs to be. */
    private const val MOST_BYTES = 40L * 1024 * 1024

    fun builtIn(id: String): BuiltIn = BUILT_IN.firstOrNull { it.id == id } ?: BUILT_IN.first()

    fun name(a: Alarm): String = if (a.sound.startsWith(OWN)) a.soundName.ifBlank { "Your sound" } else builtIn(a.sound).name

    /** The copied file, or null for a built-in one or when it's gone. */
    fun file(store: AlarmStore, sound: String): File? =
        sound.takeIf { it.startsWith(OWN) }?.let { File(store.sounds, it.removePrefix(OWN).substringAfterLast('/')) }?.takeIf { it.isFile && it.length() > 0 }

    /** Copies a sound in. Returns what to save on the alarm and its name, or null when it can't be read or isn't a sound. Off the main thread. */
    fun copy(context: Context, store: AlarmStore, uri: Uri, title: String?): Pair<String, String>? = runCatching {
        val name = title ?: context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.substringBeforeLast('.')
        val file = File(store.sounds, "s${System.currentTimeMillis()}")
        val ok = context.contentResolver.openInputStream(uri)?.use { from ->
            file.outputStream().use { to ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = from.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MOST_BYTES) return@use false
                    to.write(buffer, 0, n)
                }
                total > 0
            }
        } == true && plays(file)
        if (!ok) { file.delete(); return null }
        (OWN + file.name) to (name ?: "Your sound").take(80)
    }.getOrNull()

    private fun plays(file: File): Boolean = MediaMetadataRetriever().let { r ->
        try {
            r.setDataSource(file.path)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        } catch (_: Exception) { false } finally { runCatching { r.release() } }
    }

    /** Copied sounds no alarm uses anymore. */
    fun tidy(store: AlarmStore) {
        val used = store.book.value.alarms.map { it.sound.removePrefix(OWN) }.toSet()
        val old = System.currentTimeMillis() - 86_400_000L // one just copied may belong to an alarm you're still editing
        store.sounds.listFiles()?.filter { it.name !in used && it.lastModified() < old }?.forEach { it.delete() }
    }
}
