package com.prempoddar.oaf.ui.browser

import android.app.Application
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.ui.OafTheme
import com.prempoddar.oaf.ui.design.Appearance
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Coming back to a folder after a file should land on the same files, not at the top. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class FolderScrollTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var dir: File

    @Before fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("sdcard")
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
            .setMode("android:manage_external_storage", android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        AppGraph.init(app)
        dir = File(Environment.getExternalStorageDirectory(), "ScrollCase").apply {
            deleteRecursively()
            mkdirs()
            repeat(120) { File(this, "file %03d.txt".format(it)).writeText("x") }
        }
    }

    @Test fun comingBackLandsWhereTheFileWasOpened() {
        var open by mutableStateOf(true)
        rule.setContent {
            OafTheme(Appearance(mode = Appearance.Mode.LIGHT)) {
                if (open) FolderScreen(dir, onOpen = { open = false }, onBack = {})
                else Box(Modifier.fillMaxSize())
            }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("120 items").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("file 090.txt"))
        rule.onNodeWithText("file 090.txt").assertIsDisplayed().performClick()
        rule.runOnUiThread { open = true }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("file 090.txt").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("file 090.txt").assertIsDisplayed()
    }

    @Test fun comingBackUpLandsWhereTheFolderWas() {
        File(dir, "zzz-folder").apply {
            mkdirs()
            File(this, "inside.txt").writeText("x")
        }
        // Folders among the files, so the folder sits at the end and opening it leaves a deep spot.
        kotlinx.coroutines.runBlocking { AppGraph.prefs.update { it.copy(foldersFirst = false) } }
        rule.setContent {
            OafTheme(Appearance(mode = Appearance.Mode.LIGHT)) { FolderScreen(dir, onOpen = {}, onBack = {}) }
        }
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("121 items").fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText("zzz-folder").fetchSemanticsNodes().isEmpty()
        }
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("zzz-folder"))
        rule.onNodeWithText("zzz-folder").assertIsDisplayed().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("inside.txt").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("zzz-folder").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("zzz-folder").assertIsDisplayed()
    }
}
