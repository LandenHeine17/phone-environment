package dev.landen.env.alarms

import android.app.AlarmManager
import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.theme.EnvTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/** The Alarms page, and the file behind it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w360dp-h780dp-xxhdpi")
class AlarmsPageTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Denver")
    private val now = ZonedDateTime.of(2026, 12, 29, 23, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Before @After
    fun fresh() = AlarmStore.forget()

    private val weekdays = Alarm(1, 7, 0, days = setOf(1, 2, 3, 4, 5), label = "Class", challenges = listOf(Challenge(Challenge.Kind.Math), Challenge(Challenge.Kind.PushUps)))

    @Test
    fun aCardSaysWhenAndWhatYouHaveToDo() {
        var book by mutableStateOf(AlarmBook().save(weekdays, now, zone).save(Alarm(2, 9, 30), now, zone))
        val did = ArrayList<String>()
        val act = object : AlarmActions(app, AlarmStore.get(app)) {
            override fun edit(id: Int) { did += "edit $id" }
            override fun openRinging(nap: Int) { did += "open $nap" }
            override fun turn(id: Int, on: Boolean) { did += "turn $id $on" }
            override fun skip(id: Int) { book = book.skipNext(id, now, zone) }
        }
        rule.setContent { EnvTheme { Box(Modifier.size(344.dp, 700.dp)) { AlarmsPage(book, now, zone, h24 = false, problem = null, onFix = {}, act = act) } } }
        rule.onNodeWithText("Rings in 8 h").assertExists()
        rule.onNodeWithText("Weekdays").assertExists()
        rule.onNodeWithText("3 math problems, then 10 push-ups").assertExists()
        rule.onNodeWithText("Tomorrow").assertExists()
        rule.onNodeWithContentDescription("Alarm at 7:00 AM").assertIsOn().performClick()
        rule.onNodeWithText("Class").performClick()
        assertEquals(listOf("turn 1 false", "edit 1"), did)
        rule.onNodeWithText("Class").performTouchInput { longClick() }
        rule.onNodeWithText("Skip the next one").performClick()
        rule.onNodeWithText("Weekdays · skipping Tomorrow").assertExists()
        // Snoozed: the switch can't end it, its own screen does.
        did.clear()
        val at = now + 8 * 3_600_000
        book = AlarmBook().save(weekdays, now, zone).due(1, at, zone).snooze(1, at)
        rule.onNodeWithText("Snoozed until 7:05 AM. Tap to turn it off").assertExists()
        rule.onNodeWithContentDescription("Alarm at 7:00 AM").performClick()
        assertEquals(listOf("open 1"), did)
    }

    @Test
    fun aSavedAlarmIsAskedOfAndroidAndSurvivesABrokenFile() {
        val store = AlarmStore.get(app)
        val id = store.now { t, z -> save(Alarm(1, 7, 0), t, z) }.alarms.single().id
        val asked = { shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms }
        assertEquals(store.book.value.armed[id]!!.at, asked().single().triggerAtMs)
        store.change { it.copy(alarms = it.alarms.map { a -> a.copy(label = "Gym") }) }
        // Another process opens the same file.
        AlarmStore.forget()
        assertEquals("Gym", AlarmStore.get(app).book.value.alarm(id)!!.label)
        // Half a file: the one from before is used.
        val dir = File(app.createDeviceProtectedStorageContext().filesDir, "alarms")
        File(dir, "alarms.json").writeText("{\"alarms\":[{\"id\":1,")
        AlarmStore.forget()
        assertEquals(7, AlarmStore.get(app).book.value.alarm(id)!!.hour)
        AlarmStore.get(app).now { t, z -> delete(id, t, z) }
        assertTrue(asked().isEmpty())
        assertNull(AlarmStore.get(app).book.value.next())
    }
}
