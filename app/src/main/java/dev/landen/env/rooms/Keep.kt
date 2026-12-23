package dev.landen.env.rooms

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Google Keep, through Android's share: Keep opens with the note written, and saves it there.
 * Google's Keep API is only for company administrators, so an app like this one can't add a note behind
 * the scenes, or find out whether Keep saved it. That's why a moved note stays here until you say so.
 */
class Keep(private val context: Context) {

    fun installed(): Boolean = runCatching { context.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    /** Opens Keep with [text] in a new note. */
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

        /** A long note in pieces Keep can take, split at a line break where there is one. */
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
