package dev.landen.env.home

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private class FakeApps(initial: List<AppEntry>) : AppSource {
        override val apps = MutableStateFlow(initial)
    }

    private class FakePins(initial: List<String>) : PinSource {
        val flow = MutableStateFlow(initial)
        override val pinned: Flow<List<String>> = flow
        override suspend fun togglePin(key: String) {
            flow.value = if (key in flow.value) flow.value - key else flow.value + key
        }
    }

    private fun app(id: String, label: String) = AppEntry(key = id, label = label, packageName = "pkg.$id")

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun ReceiveTurbine<HomeUiState>.awaitUntil(check: (HomeUiState) -> Boolean): HomeUiState {
        var s = awaitItem()
        while (!check(s)) s = awaitItem()
        return s
    }

    @Test fun pinnedAppsFollowPinOrderAndSkipUninstalled() = runTest {
        val vm = HomeViewModel(
            FakeApps(listOf(app("a", "Alpha"), app("b", "Bravo"), app("c", "Charlie"))),
            FakePins(listOf("c", "gone", "a")),
        )
        vm.state.test {
            val s = awaitUntil { it.pinned.isNotEmpty() }
            assertEquals(listOf("Charlie", "Alpha"), s.pinned.map { it.label })
            assertEquals(setOf("c", "gone", "a"), s.pinnedKeys)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun togglePinAddsAndRemoves() = runTest {
        val pins = FakePins(emptyList())
        val vm = HomeViewModel(FakeApps(listOf(app("a", "Alpha"), app("b", "Bravo"))), pins)
        vm.state.test {
            awaitUntil { it.appsLoaded }
            vm.togglePin("b")
            assertEquals(listOf("Bravo"), awaitUntil { it.pinned.isNotEmpty() }.pinned.map { it.label })
            vm.togglePin("b")
            assertEquals(emptyList<AppEntry>(), awaitUntil { it.pinned.isEmpty() }.pinned)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun queryFiltersResults() = runTest {
        val vm = HomeViewModel(
            FakeApps(listOf(app("s", "Snapchat"), app("g", "GroupMe"), app("o", "Outlook"))),
            FakePins(emptyList()),
        )
        vm.state.test {
            assertEquals(3, awaitUntil { it.appsLoaded }.results.size)
            vm.setQuery("gro")
            assertEquals(listOf("GroupMe"), awaitUntil { it.query == "gro" }.results.map { it.label })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun newlyInstalledAppShowsUpLive() = runTest {
        val apps = FakeApps(listOf(app("a", "Alpha")))
        val vm = HomeViewModel(apps, FakePins(emptyList()))
        vm.state.test {
            awaitUntil { it.results.size == 1 }
            apps.apps.value = apps.apps.value + app("z", "Zoom")
            assertEquals(listOf("Alpha", "Zoom"), awaitUntil { it.results.size == 2 }.results.map { it.label })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun brokenPinStoreStillGivesAWorkingHome() = runTest {
        val brokenPins = object : PinSource {
            override val pinned: Flow<List<String>> = kotlinx.coroutines.flow.flow { throw IllegalStateException("disk") }
            override suspend fun togglePin(key: String) = throw IllegalStateException("disk")
        }
        val vm = HomeViewModel(FakeApps(listOf(app("a", "Alpha"))), brokenPins)
        vm.state.test {
            val s = awaitUntil { it.appsLoaded }
            assertEquals(emptyList<AppEntry>(), s.pinned)
            vm.togglePin("a") // must not crash
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun modePinsReplaceMainPinsAndHiddenAppsDropOff() = runTest {
        val mode = MutableStateFlow(ModeHome())
        val vm = HomeViewModel(
            FakeApps(listOf(app("a", "Alpha"), app("b", "Bravo"), app("c", "Charlie"))),
            FakePins(listOf("a", "b")),
            modeHome = mode,
        )
        vm.state.test {
            assertEquals(listOf("a", "b"), awaitUntil { it.pinned.size == 2 }.pinned.map { it.key })
            mode.value = ModeHome(pinnedApps = listOf("c", "a"))
            assertEquals(listOf("c", "a"), awaitUntil { it.pinned.firstOrNull()?.key == "c" }.pinned.map { it.key })
            mode.value = ModeHome(pinnedApps = null, hiddenApps = setOf("b"))
            assertEquals(listOf("a"), awaitUntil { it.pinned.size == 1 }.pinned.map { it.key })
            cancelAndIgnoreRemainingEvents()
        }
    }
}
