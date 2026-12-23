package dev.landen.env.notifications

import android.app.Application
import android.app.Notification
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.SafeModeStore
import dev.landen.env.core.SettingsStore
import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.Pipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Samsung's bar, as Android keeps it: what's snoozed is off the bar and comes back by itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PanelHiderTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val settings = SettingsStore(app)
    private val safeMode = SafeModeStore(app)
    private val live = LiveNotifications()
    private val pipeline = Pipeline(Handlers(), { emptySet() }, { emptyList() }, learned = { settings.current.learnedRules })
    private var time = 1_000_000L

    private inner class Bar : PanelHider.Bar {
        val up = LinkedHashMap<String, StatusBarNotification>()
        val away = LinkedHashMap<String, StatusBarNotification>()
        val asked = ArrayList<Pair<String, Long>>()
        /** The app took it back while it was snoozed. Android keeps it on the list and doesn't say. */
        val stopped = HashSet<String>()
        var loud = false

        override fun snooze(key: String, millis: Long) {
            asked += key to millis
            (up.remove(key) ?: away[key])?.let { away[key] = it }
        }
        override fun showing() = up.values.toList()
        override fun snoozed() = away.values.toList()
        override fun isLoud(key: String) = loud

        /** The snooze ran out. */
        fun comeBack(key: String) {
            val sbn = away.remove(key) ?: return
            if (key !in stopped) post(sbn)
        }
    }

    private val bar = Bar()
    private var hider = newHider()

    private fun newHider() = PanelHider(
        app, settings, safeMode, live, pipeline, extract = ::prepared, listener = { bar }, scope = CoroutineScope(Dispatchers.Unconfined), now = { time },
    )

    private fun prepared(sbn: StatusBarNotification) = pipeline.prepare(
        Captured(
            packageName = sbn.packageName, appLabel = sbn.packageName.substringAfterLast('.'), key = sbn.key, postTime = sbn.postTime,
            title = sbn.notification.extras.getString(Notification.EXTRA_TITLE), isOngoing = true, flags = sbn.notification.flags,
        ),
    )

    @Suppress("DEPRECATION")
    private fun sbn(pkg: String, title: String = "Connected", at: Long = 1) = StatusBarNotification(
        pkg, pkg, 7, null, 10_001, 0, 0,
        Notification().apply { extras.putString(Notification.EXTRA_TITLE, title); flags = Notification.FLAG_ONGOING_EVENT }, Process.myUserHandle(), at,
    )

    /** What the listener does with a post. */
    private fun post(sbn: StatusBarNotification) {
        bar.up[sbn.key] = sbn
        val p = prepared(sbn)!!
        live.put(sbn, null, p)
        pipeline.running(p)?.let(hider::onPosted)
    }

    private val vpn = sbn("com.tailscale.ipn")
    private val maps = sbn("com.google.android.apps.maps")

    @Test fun tailscaleLeavesTheBarAndMapsStays() {
        post(vpn); post(maps)
        assertEquals(listOf(vpn.key to PanelHider.HIDE_FOR), bar.asked)
        assertTrue(hider.isHidden(vpn.key))
        assertFalse(hider.isHidden(maps.key))
        assertNotNull("still in the Running row", live.get(vpn.key))
    }

    @Test fun itIsHiddenAgainEachTimeItComesBack() {
        post(vpn)
        bar.comeBack(vpn.key)
        assertEquals(2, bar.asked.size)
        assertTrue(vpn.key in bar.away)
    }

    @Test fun switchingItOffBringsItBackAtOnceAndOnHidesIt() {
        post(vpn); post(maps)
        settings.update { it.copy(panelHidden = emptySet()) }
        hider.sync()
        assertEquals(vpn.key to 1L, bar.asked.last())
        bar.comeBack(vpn.key)
        assertTrue("and it stays", vpn.key in bar.up)
        assertFalse(hider.isHidden(vpn.key))
        settings.update { it.copy(panelHidden = setOf("com.google.android.apps.maps")) }
        hider.sync()
        assertTrue(maps.key in bar.away && vpn.key in bar.up)
    }

    @Test fun safeModeBringsEverythingBack() {
        post(vpn)
        safeMode.set(true)
        hider.sync()
        assertEquals(vpn.key to 1L, bar.asked.last())
        // Also when the app was restarted by the crash and knows nothing but the saved keys.
        safeMode.set(false); bar.comeBack(vpn.key)
        safeMode.set(true); live.clear()
        hider = newHider()
        hider.onConnected()
        assertEquals(vpn.key to 1L, bar.asked.last())
        assertFalse(hider.isHidden(vpn.key))
    }

    @Test fun aRestartFindsTheHiddenOnesAgain() {
        post(vpn)
        // One you snoozed yourself in Samsung's panel is none of our business.
        val yours = sbn("com.yours"); bar.away[yours.key] = yours
        live.clear()
        hider = newHider()
        hider.onConnected()
        assertNotNull(live.get(vpn.key))
        assertNull(live.get(yours.key))
        assertTrue(hider.isHidden(vpn.key))
        // Gone while we weren't there (a reboot).
        bar.away.clear(); live.clear()
        hider = newHider()
        hider.onConnected()
        assertFalse(hider.isHidden(vpn.key))
    }

    @Test fun hiddenOnesKeepTheirTextCurrent() {
        settings.update { it.copy(panelHidden = setOf("com.google.android.apps.maps")) }
        post(maps)
        bar.away[maps.key] = sbn("com.google.android.apps.maps", "Turn left", at = 2)
        hider.refresh()
        assertEquals("Turn left", live.get(maps.key)!!.prepared!!.captured.title)
    }

    @Test fun aStoppedAppLeavesTheRow() {
        post(vpn)
        bar.stopped += vpn.key
        assertFalse("just checked", hider.askIfStillThere())
        time += PanelHider.CHECK_AFTER
        assertTrue(hider.askIfStillThere())
        bar.comeBack(vpn.key)
        hider.refresh()
        assertNull(live.get(vpn.key))
        assertFalse(hider.isHidden(vpn.key))
    }

    @Test fun aRunningOneSurvivesTheCheck() {
        post(vpn)
        time += PanelHider.CHECK_AFTER
        hider.askIfStillThere()
        bar.comeBack(vpn.key)
        hider.refresh()
        assertNotNull(live.get(vpn.key))
        assertTrue("and is hidden again", vpn.key in bar.away)
    }

    @Test fun oneThatMakesASoundIsLeftAlone() {
        bar.loud = true
        post(vpn)
        assertEquals(PanelHider.HIDE_LOUD_FOR, bar.asked.single().second)
        time += PanelHider.CHECK_AFTER
        assertFalse(hider.askIfStillThere())
    }

    @Test fun aRuleCanPutItInAndTakeItOut() {
        val rule = LearnedRule("r", "com.vpn", "Vpn", LearnScope.App, null, emptyList(), LearnAction.Persistent, 1)
        settings.update { it.copy(learnedRules = listOf(rule), panelHidden = setOf("com.vpn")) }
        val plain = sbn("com.vpn").also { it.notification.flags = 0 }
        // The test's copy always says ongoing, so make it an ordinary one.
        val p = pipeline.prepare(Captured(packageName = "com.vpn", key = plain.key, postTime = 1, title = "Protected"))!!
        bar.up[plain.key] = plain
        live.put(plain, null, p)
        hider.sync()
        assertTrue(plain.key in bar.away)
        settings.update { it.copy(learnedRules = emptyList()) }
        hider.sync()
        assertEquals(plain.key to 1L, bar.asked.last())
    }
}
