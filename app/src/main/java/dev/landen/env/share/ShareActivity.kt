package dev.landen.env.share

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import dev.landen.env.EnvApp
import dev.landen.env.MainActivity
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.ideas.IdeaInput
import dev.landen.env.ideas.IdeaStatus
import dev.landen.env.ideas.ReviewText
import dev.landen.env.notifications.model.Section
import dev.landen.env.status.Used
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Share to Phone Env" from Outlook, a browser or a PDF viewer: reads the whole text once, for
 * dates buried past a notification's preview. Shared text can only ever create Review cards; it
 * never writes to a calendar, whatever it says. Nothing is kept but the card's fields.
 */
class ShareActivity : ComponentActivity() {
    private var message by mutableStateOf<String?>(null)
    private var openReview by mutableStateOf(false)
    private var saved by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        } else null
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
        val container = (application as EnvApp).container
        if (savedInstanceState == null) container.uses.add(Used.SharedIn)

        setContent {
            EnvTheme {
                val m = message
                if (m != null) {
                    AlertDialog(
                        onDismissRequest = { finish() },
                        title = { Text("Phone Env") },
                        text = { Text(m) },
                        confirmButton = {
                            if (openReview) {
                                TextButton(onClick = {
                                    startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_SCREEN, MainActivity.SCREEN_REVIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    finish()
                                }) { Text("Open Review") }
                            } else {
                                TextButton(onClick = { finish() }) { Text("OK") }
                            }
                        },
                        dismissButton = when {
                            openReview -> ({ TextButton(onClick = { finish() }) { Text("Done") } })
                            // No plan in it, but maybe worth keeping.
                            !text.isNullOrBlank() && !saved -> ({
                                TextButton(onClick = {
                                    container.notes.add(listOfNotNull(subject?.takeIf { it.isNotBlank() && it !in text }, text).joinToString("\n"))
                                    saved = true
                                    message = "Saved in Notes."
                                }) { Text("Save as a note") }
                            })
                            else -> null
                        },
                    )
                }
            }
        }

        if (text.isNullOrBlank()) {
            message = "There was no text to read in that."
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    container.ideas.consider(
                        IdeaInput(
                            packageName = referrer?.host ?: "shared",
                            appLabel = "Shared",
                            section = Section.Updates,
                            sender = null,
                            title = subject?.take(200),
                            text = text.take(MAX_CHARS),
                            postTime = System.currentTimeMillis(),
                            isConversation = false,
                            fromShare = true,
                        ),
                    )
                }.getOrNull()
            }
            message = when {
                result == null -> "I didn't find a date or a plan in that."
                result.status == IdeaStatus.ALREADY -> "${result.title} is already on your calendar."
                result.status == IdeaStatus.SKIPPED -> "${result.title} looks like something you skip, so it's under Skipped in Review."
                else -> {
                    openReview = true
                    val w = ReviewText.whenText(result.startAt, result.hasTime, System.currentTimeMillis())
                    "Sent to Review: ${result.title}${w?.let { ", $it" } ?: ""}."
                }
            }
        }
    }

    private companion object {
        /** Long emails are cut; the plan is almost always near the top. */
        const val MAX_CHARS = 6_000
    }
}
