package dev.landen.env.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {

    @Test fun versionCodeComesFromTheTagsLastNumber() {
        assertEquals(42, UpdateLogic.versionCodeFromTag("v0.1.42"))
        assertEquals(7, UpdateLogic.versionCodeFromTag("build-7"))
        assertNull(UpdateLogic.versionCodeFromTag("latest"))
    }

    @Test fun stableAndDevPickTheirOwnApk() {
        val assets = listOf(
            ReleaseAsset("phone-env-dev-42.apk", "https://github.com/x/dev", 1),
            ReleaseAsset("phone-env-42.apk", "https://github.com/x/stable", 1),
        )
        assertEquals("phone-env-42.apk", UpdateLogic.pickAsset(assets, "phone-env-")?.name)
        assertEquals("phone-env-dev-42.apk", UpdateLogic.pickAsset(assets, "phone-env-dev-")?.name)
        assertNull(UpdateLogic.pickAsset(assets.take(1), "phone-env-"))
    }

    @Test fun onlyHigherVersionsCount() {
        assertTrue(UpdateLogic.isNewer(43, 42))
        assertFalse(UpdateLogic.isNewer(42, 42))
        assertFalse(UpdateLogic.isNewer(41, 42))
    }

    @Test fun parsesGitHubReleaseJson() {
        val json = """
            {
              "tag_name": "v0.1.12",
              "body": "M1 skeleton",
              "assets": [
                {"name": "phone-env-12.apk", "size": 5000000,
                 "browser_download_url": "https://github.com/LandenHeine17/phone-environment/releases/download/v0.1.12/phone-env-12.apk"},
                {"name": "phone-env-dev-12.apk", "size": 9000000,
                 "browser_download_url": "https://github.com/LandenHeine17/phone-environment/releases/download/v0.1.12/phone-env-dev-12.apk"}
              ]
            }
        """.trimIndent()
        val stable = UpdateLogic.parseRelease(json, "phone-env-")!!
        assertEquals(12, stable.versionCode)
        assertEquals("phone-env-12.apk", stable.asset.name)
        assertEquals(5_000_000L, stable.asset.size)
        assertEquals("phone-env-dev-12.apk", UpdateLogic.parseRelease(json, "phone-env-dev-")!!.asset.name)
    }

    @Test fun aProfileGoesWithItsOwnApk() {
        val apk = ReleaseAsset("phone-env-42.apk", "https://github.com/x/a", 1)
        val dm = ReleaseAsset("phone-env-42.dm", "https://github.com/x/d", 9_000)
        val dev = ReleaseAsset("phone-env-dev-42.dm", "https://github.com/x/dd", 9_000)
        assertEquals(dm, UpdateLogic.pickProfile(listOf(dev, dm, apk), apk))
        assertNull(UpdateLogic.pickProfile(listOf(dev, apk), apk))
        assertNull(UpdateLogic.pickProfile(listOf(dm.copy(downloadUrl = "https://evil.example/d")), apk))
        assertNull(UpdateLogic.pickProfile(listOf(dm.copy(size = 50_000_000)), apk))
        // Older updates only ever look for an APK, so the extra file doesn't confuse them.
        assertEquals(apk, UpdateLogic.pickAsset(listOf(dm, dev, apk), "phone-env-"))
    }

    @Test fun rejectsDownloadsNotFromGitHub() {
        val json = """{"tag_name":"v0.1.3","assets":[{"name":"phone-env-3.apk","size":1,"browser_download_url":"https://evil.example/phone-env-3.apk"}]}"""
        assertNull(UpdateLogic.parseRelease(json, "phone-env-"))
    }
}
