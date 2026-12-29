package com.prempoddar.oaf.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    private val good = """{"versionCode":19,"versionName":"2.1.8","url":"https://example.com/OAF.apk","size":69088543}"""

    @Test fun readsAManifest() {
        val m = Updater.parseManifest(good)!!
        assertEquals(19, m.versionCode)
        assertEquals("2.1.8", m.versionName)
        assertEquals("https://example.com/OAF.apk", m.url)
        assertEquals(69088543L, m.size)
    }

    @Test fun ignoresUnknownFields() {
        val m = Updater.parseManifest("""{"versionCode":19,"versionName":"2.1.8","url":"https://example.com/a.apk","notes":"hi"}""")
        assertEquals(19, m?.versionCode)
    }

    @Test fun refusesBodiesThatAreNotManifests() {
        assertNull(Updater.parseManifest("not json"))
        assertNull(Updater.parseManifest("""{"versionCode":0,"versionName":"2.1.8","url":"https://example.com/a.apk"}"""))
        assertNull(Updater.parseManifest("""{"versionCode":19,"versionName":"","url":"https://example.com/a.apk"}"""))
    }

    @Test fun refusesPlainHttp() {
        assertNull(Updater.parseManifest("""{"versionCode":19,"versionName":"2.1.8","url":"http://example.com/a.apk"}"""))
    }

    @Test fun forkBuildsNeverSelfUpdate() {
        assertTrue(Updater.isForkPackage("com.prempoddar.oaf.fa"))
        assertFalse(Updater.isForkPackage("com.prempoddar.oaf"))
    }

    @Test fun versionNamesCannotEscapeTheUpdatesFolder() {
        assertEquals("4.0.0", Updater.safeVersionName("4.0.0"))
        assertEquals("_.._.._x", Updater.safeVersionName("../../x"))
        assertEquals("update", Updater.safeVersionName(".."))
        assertEquals("update", Updater.safeVersionName(""))
        assertFalse(Updater.safeVersionName("../../x").contains('/'))
    }

    @Test fun knowsWhichInstallersUpdateThemselves() {
        assertTrue(Updater.isStore("org.fdroid.fdroid"))
        assertTrue(Updater.isStore("org.fdroid.fdroid.privileged"))
        assertTrue(Updater.isStore("org.fdroid.basic"))
        assertTrue(Updater.isStore("com.looker.droidify"))
        assertTrue(Updater.isStore("com.machiav3lli.fdroid"))
        assertTrue(Updater.isStore("com.android.vending"))
        assertFalse(Updater.isStore("com.android.packageinstaller"))
        assertFalse(Updater.isStore("com.google.android.packageinstaller"))
        assertFalse(Updater.isStore(null))
    }
}
