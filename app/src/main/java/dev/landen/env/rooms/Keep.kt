package dev.landen.env.rooms

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Google Keep, through Android's share: Phone Env opens Keep with the note written, and Keep saves it.
 * Google's Keep API is only for company administrators, so an app like this one can't add a note
 * behind the scenes or read your notes; Keep's own widget shows them instead.
 */
class Keep(private val context: Context, private val notes: NotesStore) {

    fun installed(): Boolean = runCatching { context.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    /** Opens Keep with [text] in a new note. False when Keep isn't there or can't take it; the text is kept either way. */
    fun add(text: String): Boolean {
        val note = notes.add(text) ?: return false
        return send(note)
    }

    fun send(note: NoteOut): Boolean = share(note.text).also { if (it) notes.handed(note.id) }

    /** Opens Keep with [text], without keeping a copy (for the old page, which stays until you delete it). */
    fun share(text: String): Boolean = runCatching { context.startActivity(shareIntent(text)) }.isSuccess

    fun open(): Boolean = runCatching {
        context.startActivity(context.packageManager.getLaunchIntentForPackage(PACKAGE)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    fun openStore(): Boolean = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    companion object {
        const val PACKAGE = "com.google.android.keep"
        /** Keep's notes stop a little under 20,000 characters. */
        const val NOTE_MAX = 19_000

        // A task of its own each time: otherwise Android can bring back the last shared note instead of this one.
        fun shareIntent(text: String): Intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .setPackage(PACKAGE)
            .putExtra(Intent.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

        /** A long page in pieces Keep can take, split at a line break where there is one. */
        fun parts(text: String, max: Int = NOTE_MAX): List<String> {
            val out = ArrayList<String>()
            var rest = text.trim()
            while (rest.length > max) {
                val cut = rest.lastIndexOf('\n', max).takeIf { it > max / 2 } ?: rest.lastIndexOf(' ', max).takeIf { it > max / 2 } ?: max
                out += rest.substring(0, cut).trim()
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) out += rest
            return out
        }
    }
}
