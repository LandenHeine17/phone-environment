package dev.landen.env.core.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit

/**
 * Asks for permissions. After two "Don't allow"s Android stops showing its box and says no by
 * itself; only then does this open the app's page in Android's settings, so a plain "Don't allow"
 * is just a no.
 */
@Composable
fun rememberPermissionAsk(onAnswer: (allowed: Boolean) -> Unit): (List<String>) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val answer by rememberUpdatedState(onAnswer)
    fun couldExplain(permissions: List<String>) = permissions.any { activity?.shouldShowRequestPermissionRationale(it) == true }
    var before by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val refused = result.filterValues { !it }.keys.toList()
        if (refused.isNotEmpty() && PermissionRule.androidSaidNoItself(couldExplainBefore = before, couldExplainNow = couldExplain(refused), askedBefore = asked)) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        // Empty = the box was interrupted, not answered.
        if (result.isNotEmpty()) answer(refused.isEmpty())
    }
    return ask@{ permissions ->
        val missing = permissions.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            answer(true)
            return@ask
        }
        val prefs = context.getSharedPreferences("asked_permissions", Context.MODE_PRIVATE)
        before = couldExplain(missing)
        asked = missing.all { prefs.getBoolean(it, false) }
        prefs.edit { missing.forEach { putBoolean(it, true) } }
        runCatching { launcher.launch(missing.toTypedArray()) }
    }
}

object PermissionRule {
    /**
     * Android only offers to "explain" a permission between the first and the second no. Asked before,
     * and nothing to explain before or after, means no box was shown at all. Pure, tested.
     */
    fun androidSaidNoItself(couldExplainBefore: Boolean, couldExplainNow: Boolean, askedBefore: Boolean): Boolean =
        askedBefore && !couldExplainBefore && !couldExplainNow
}
