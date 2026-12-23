package dev.landen.env.backup

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.data.EnvDatabase
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.modes.HomeCard
import dev.landen.env.modes.Mode
import dev.landen.env.modes.ModeRepository
import dev.landen.env.modes.Rule
import dev.landen.env.modes.RuleType
import dev.landen.env.notifications.model.Section
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Restoring a backup: modes get new ids, and their looks and pictures have to follow them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RestoreTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(app, EnvDatabase::class.java).allowMainThreadQueries().build()
    private val modes = ModeRepository({ db })
    private val looks = ModeLooksStore(app)

    @After fun tearDown() = db.close()

    private fun mode(id: Long, name: String, default: Boolean = false) =
        Mode(id, name, 0xFF8AB4F8, if (default) 0 else 30, null, emptySet(), Section.entries.toSet(), HomeCard.DEFAULT_ORDER, default)

    @Test
    fun looksInTheBackupFollowTheirModes() = runBlocking {
        modes.ensureSeeded()
        val b = Backup(
            listOf(mode(41, "Free", default = true), mode(42, "Climbing")),
            listOf(Rule(7, 42, RuleType.Time, startMinute = 600, endMinute = 660)),
            listOf(BackupTodo("Call mom", null, false, false, 5L, null)),
            looks = mapOf(42L to ModeLook(Backdrop.Gradient, 0.5f, grayscale = true)),
        )
        assertEquals(1, Restore.storage(db, modes, looks, b, app.contentResolver))
        val climbing = modes.modes().first { it.name == "Climbing" }
        assertEquals(ModeLook(Backdrop.Gradient, 0.5f, grayscale = true), looks.get(climbing.id))
        assertEquals(listOf(climbing.id), db.modes().rules().map { it.modeId })
        assertEquals("restoring twice adds nothing", 0, Restore.storage(db, modes, looks, b, app.contentResolver))
    }

    @Test
    fun anOldBackupKeepsHowAModeWithTheSameNameChangesThePhone() = runBlocking {
        modes.ensureSeeded()
        val wind = modes.modes().first { it.name == "Wind-down" }
        looks.set(wind.id, ModeLook(grayscale = true))
        looks.setBackground(ModeLook(Backdrop.Gradient, 0.2f))
        val b = Backup(listOf(mode(1, "Free", default = true), mode(2, "wind-down"), mode(3, "Class")), emptyList(), emptyList())
        Restore.storage(db, modes, looks, b, app.contentResolver)
        assertEquals("an old backup brings its own modes back", setOf("Free", "wind-down", "Class"), modes.modes().map { it.name }.toSet())
        assertTrue(looks.get(modes.modes().first { it.name == "wind-down" }.id).grayscale)
        assertEquals("it says nothing about the background", ModeLook(Backdrop.Gradient, 0.2f), looks.background)
    }

    @Test
    fun theBackgroundComesBackAndAPhotoThatIsNotHereFallsBack() = runBlocking {
        modes.ensureSeeded()
        val main = listOf(mode(1, "Normal", default = true))
        Restore.storage(db, modes, looks, Backup(main, emptyList(), emptyList(), background = ModeLook(Backdrop.Gradient, 0.5f)), app.contentResolver)
        assertEquals(ModeLook(Backdrop.Gradient, 0.5f), looks.background)
        Restore.storage(db, modes, looks, Backup(main, emptyList(), emptyList(), background = ModeLook(Backdrop.Photo, 0.4f)), app.contentResolver)
        assertEquals(ModeLook(Backdrop.Tinted, 0.4f), looks.background)
        val text = BackupFormat.encode(Backup(main, emptyList(), emptyList(), background = ModeLook(Backdrop.Album, 0.4f, albumEvery = 60)), 5L)
        assertEquals(ModeLook(Backdrop.Album, 0.4f, albumEvery = 60), BackupFormat.decode(text).background)
        assertEquals(null, BackupFormat.decode(org.json.JSONObject(text).put("version", 6).apply { remove("background") }.toString()).background)
    }

    @Test
    fun looksRoundTripAndOlderFilesHaveNone() {
        val b = Backup(listOf(mode(1, "Free", default = true), mode(2, "Class")), emptyList(), emptyList(), looks = mapOf(2L to ModeLook(Backdrop.Album, 0.25f, quietStatusBar = true, albumEvery = 60)))
        val text = BackupFormat.encode(b, 5L)
        assertEquals(b.looks, BackupFormat.decode(text).looks)
        // Version 5, as v0.1.56 wrote it: no "look" on any mode.
        val v5 = org.json.JSONObject(text).put("version", 5)
        val list = v5.getJSONArray("modes")
        for (i in 0 until list.length()) list.getJSONObject(i).remove("look")
        val old = BackupFormat.decode(v5.toString())
        assertTrue(old.looks.isEmpty())
        assertEquals(listOf("Free", "Class"), old.modes.map { it.name })
    }
}
