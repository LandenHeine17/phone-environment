package dev.landen.env.voice

import dev.landen.env.home.AppEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppMatcherTest {

    private fun app(label: String, pkg: String, work: Boolean = false) =
        AppEntry(key = "$pkg/.Main#${if (work) 10 else 0}", label = label, packageName = pkg, isWorkProfile = work)

    private val apps = listOf(
        app("Spotify", "com.spotify.music"),
        app("Instagram", "com.instagram.android"),
        app("Snapchat", "com.snapchat.android"),
        app("Chrome", "com.android.chrome"),
        app("Google", "com.google.android.googlequicksearchbox"),
        app("Messages", "com.samsung.android.messaging"),
        app("Gmail", "com.google.android.gm"),
        app("Outlook", "com.microsoft.office.outlook"),
        app("Outlook", "com.microsoft.office.outlook", work = true),
        app("Calendar", "com.google.android.calendar"),
        app("Calendar", "com.samsung.android.calendar"),
        app("WhatsApp", "com.whatsapp"),
        app("GroupMe", "com.groupme.android"),
        app("YouTube", "com.google.android.youtube"),
        app("YT Music", "com.google.android.apps.youtube.music"),
        app("Maps", "com.google.android.apps.maps"),
        app("Canvas Student", "com.instructure.candroid"),
        app("Bambu Handy", "com.bambulab.bambuhandy"),
        app("Lock Party", "com.example.lockparty"),
        app("Camera", "com.sec.android.app.camera"),
        app("Clock", "com.sec.android.app.clockpackage"),
    )

    private fun opens(vararg heard: String): String? =
        (AppMatcher.match(heard.toList(), apps) as? AppMatcher.Result.Open)?.app?.label

    private fun opensPkg(vararg heard: String): String? =
        (AppMatcher.match(heard.toList(), apps) as? AppMatcher.Result.Open)?.app?.packageName

    @Test fun plainNamesOpen() {
        assertEquals("Spotify", opens("Spotify"))
        assertEquals("Instagram", opens("instagram"))
        assertEquals("WhatsApp", opens("what's app"))
        assertEquals("GroupMe", opens("group me"))
        assertEquals("Canvas Student", opens("canvas student"))
        assertEquals("Lock Party", opens("lock party"))
    }

    @Test fun extraWordsAreIgnored() {
        assertEquals("Spotify", opens("open Spotify"))
        assertEquals("Snapchat", opens("open up snapchat please"))
        assertEquals("Chrome", opens("launch the chrome app"))
        assertEquals("Gmail", opens("Gmail."))
    }

    @Test fun nicknamesWork() {
        assertEquals("Instagram", opens("insta"))
        assertEquals("Messages", opens("texts"))
        assertEquals("YT Music", opens("YouTube Music"))
        assertEquals("Canvas Student", opens("canvas"))
        assertEquals("Bambu Handy", opens("bambu"))
    }

    @Test fun theGoogleAppStaysTheGoogleApp() {
        assertEquals("com.google.android.googlequicksearchbox", opensPkg("Google"))
        assertEquals("com.android.chrome", opensPkg("Google Chrome"))
        assertEquals("com.google.android.apps.maps", opensPkg("Google Maps"))
    }

    @Test fun smallMishearingsStillOpen() {
        assertEquals("Spotify", opens("spotifi"))
        assertEquals("Instagram", opens("instagrams"))
        // The second guess is right when the first is junk.
        assertEquals("Snapchat", opens("snap shot", "Snapchat"))
    }

    @Test fun personalCopyBeatsWorkCopy() {
        val r = AppMatcher.match(listOf("outlook"), apps) as AppMatcher.Result.Open
        assertEquals(false, r.app.isWorkProfile)
    }

    @Test fun twoAppsWithTheSameNameAsk() {
        val clocks = apps + app("Clock", "com.google.android.deskclock")
        val r = AppMatcher.match(listOf("clock"), clocks)
        assertTrue(r is AppMatcher.Result.NotSure)
        val hint = (r as AppMatcher.Result.NotSure).hint!!
        assertTrue(hint, hint.contains("Google Clock") && hint.contains("Samsung Clock"))
    }

    @Test fun calendarMeansGoogleCalendar() {
        assertEquals("com.google.android.calendar", opensPkg("calendar"))
        assertEquals("com.google.android.calendar", opensPkg("open my calendar", "calendar"))
        assertEquals("com.google.android.calendar", opensPkg("google calendar"))
        assertEquals("com.samsung.android.calendar", opensPkg("samsung calendar"))
    }

    @Test fun unclearSpeechIsNotSure() {
        assertTrue(AppMatcher.match(listOf("what's the weather tomorrow"), apps) is AppMatcher.Result.NotSure)
        assertTrue(AppMatcher.match(listOf("cl"), apps) is AppMatcher.Result.NotSure)
        assertTrue(AppMatcher.match(listOf(""), apps) is AppMatcher.Result.NotSure)
        assertTrue(AppMatcher.match(emptyList(), apps) is AppMatcher.Result.NotSure)
        assertTrue(AppMatcher.match(listOf("open"), apps) is AppMatcher.Result.NotSure)
    }

    @Test fun cleanRemovesFiller() {
        assertEquals("spotify", AppMatcher.clean("Open Spotify, please"))
        assertEquals("snapchat", AppMatcher.clean("can you open the Snapchat app"))
        assertEquals("", AppMatcher.clean("open"))
    }

    @Test fun similarityBasics() {
        assertEquals(1f, AppMatcher.similarity("you tube", "youtube"), 0.001f)
        assertTrue(AppMatcher.similarity("insta", "instagram") >= AppMatcher.SURE)
        assertTrue(AppMatcher.similarity("ins", "instagram") < AppMatcher.SURE)
    }
}
