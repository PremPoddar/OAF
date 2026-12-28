package com.prempoddar.oaf.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.ui.browser.AppsScreen
import com.prempoddar.oaf.ui.browser.FilesHome
import com.prempoddar.oaf.ui.browser.FolderScreen
import com.prempoddar.oaf.ui.browser.SettingsScreen
import com.prempoddar.oaf.ui.design.Appearance
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.foundation.layout.statusBarsPadding

/** Draws real screens to build/screens to check light, dark and landscape without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
open class ScreensTest {
    /** Where the pictures go; the tablet runs below draw the same screens into their own folders. */
    protected open val out = "build/screens"

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun setUp() {
        // Draw the app as it looks once "All files access" is allowed, with a few files about.
        val app = ApplicationProvider.getApplicationContext<Application>()
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("sdcard")
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
            .setMode("android:manage_external_storage", android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        sampleFolder()
        AppGraph.init(ApplicationProvider.getApplicationContext())
    }

    private fun shoot(name: String, appearance: Appearance, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { OafTheme(appearance) { content() } }
        repeat(8) { Thread.sleep(100); rule.mainClock.advanceTimeBy(250) }
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(bitmap)) }
        File(out).apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val light = Appearance(mode = Appearance.Mode.LIGHT)
    private val dark = Appearance(mode = Appearance.Mode.DARK)

    private fun sampleFolder(): File {
        val root = Environment.getExternalStorageDirectory()
        return File(root, "Documents/Trip").apply {
            mkdirs()
            File(this, "Bookings").mkdirs()
            File(this, "Photos").mkdirs()
            File(this, "itinerary.pdf").writeText("x".repeat(240_000))
            File(this, "budget.xlsx").writeText("x".repeat(18_000))
            File(this, "notes.md").writeText("# Notes")
            File(this, "song.mp3").writeText("x")
            File(this, ".hidden").writeText("x")
        }
    }

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun shareDark() {
        // Saved settings, so no password has to be made with the phone's keystore.
        File(ApplicationProvider.getApplicationContext<Application>().filesDir, "ftp.json").writeText("""{"secret":"x","user":"prem"}""")
        shoot("share-dark", dark) { com.prempoddar.oaf.ui.browser.ShareScreen {} }
    }

    /** An app package as the install screen shows it (Android's APK reader doesn't run in tests). */
    @Test fun installApp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val icon = javaClass.classLoader!!.getResourceAsStream("media/loadstone.png")!!.use { android.graphics.BitmapFactory.decodeStream(it) }
        val apk = File(app.cacheDir, "Loadstone-1.1.apk").apply { writeText("x") }
        val info = com.prempoddar.oaf.ui.viewers.ApkInfo(
            "Loadstone", android.graphics.drawable.BitmapDrawable(app.resources, icon), "com.prempoddar.loadstone", "1.1", 2, 26, 36,
            listOf("ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_LOCATION", "POST_NOTIFICATIONS", "RECORD_AUDIO", "VIBRATE").map { "android.permission.$it" },
            "3B:9A:41:C7:0E:52:D8:6F:A1:24:7C:E9:5B:10:83:F6:2D:C4:97:38:E0:5A:6B:11:F2:8C:43:D9:70:AE:15:B6", null, 3_099_342,
        )
        shoot("install-dark", dark) { com.prempoddar.oaf.ui.viewers.ApkScreen(com.prempoddar.oaf.io.DocSource.fromFile(apk), onBack = {}, known = info) }
    }

    /** Sharing over Wi-Fi while it's on, with someone connected. */
    @Test fun shareOn() {
        File(ApplicationProvider.getApplicationContext<Application>().filesDir, "ftp.json").writeText("""{"secret":"x","user":"prem"}""")
        com.prempoddar.oaf.files.FtpShare.update {
            it.copy(running = true, addresses = listOf(com.prempoddar.oaf.files.FtpShare.Address("ftp://192.168.1.24:2121", "Wi-Fi")), clients = 1,
                log = listOf("18:42  192.168.1.10 uploaded /Download/holiday.zip", "18:40  192.168.1.10 signed in", "18:39  Sharing /storage/emulated/0"))
        }
        try {
            shoot("share-on", dark) { com.prempoddar.oaf.ui.browser.ShareScreen {} }
        } finally {
            com.prempoddar.oaf.files.FtpShare.update { com.prempoddar.oaf.files.FtpShare.State() }
        }
    }

    @Test fun homeLight() = shoot("home-light", light) { FilesHome({}, {}) }
    @Test fun homeDark() = shoot("home-dark", dark) { FilesHome({}, {}) }
    @Test fun folderDark() = sampleFolder().let { f -> shoot("folder-dark", dark) { FolderScreen(f, onOpen = {}, onBack = {}) } }
    @Test fun folderLight() = sampleFolder().let { f -> shoot("folder-light", light) { FolderScreen(f, onOpen = {}, onBack = {}) } }
    @Test fun appsDark() = shoot("apps-dark", dark) { AppsScreen {} }
    @Test fun settingsDark() = shoot("settings-dark", dark) { SettingsScreen({}, {}, {}, {}, {}, {}, {}) }

    private fun sheet(name: String, a: Appearance, content: @Composable () -> Unit) = shoot(name, a) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalInspectionMode provides true) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.statusBarsPadding()) { content() }
        }
    }

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun batchLight() = shoot("batch-light", light) { com.prempoddar.oaf.ui.edit.BatchScreen {} }

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun serverSheet() = sheet("server-light", light) { com.prempoddar.oaf.ui.browser.ServerDialog(null, {}) }

    @Config(qualifiers = "w411dp-h1300dp-xxhdpi")
    @Test fun compressSheet() = sampleFolder().let { f -> sheet("compress-dark", dark) { com.prempoddar.oaf.ui.browser.CompressDialog(listOf(File(f, "itinerary.pdf"), File(f, "Photos")), {}, {}) } }

    @Config(qualifiers = "w411dp-h1900dp-xxhdpi")
    @Test fun appearanceLight() = shoot("appearance-light", light) { com.prempoddar.oaf.ui.design.AppearanceScreen(light, OAF_BRAND, {}, {}) }

    @Config(qualifiers = "w411dp-h1900dp-xxhdpi")
    @Test fun appearanceDark() = shoot("appearance-dark", dark.copy(dusk = true)) { com.prempoddar.oaf.ui.design.AppearanceScreen(dark.copy(dusk = true), OAF_BRAND, {}, {}) }

    private fun samplePicture(): File {
        val b = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(b).apply {
            drawColor(android.graphics.Color.rgb(70, 120, 190))
            drawCircle(800f, 300f, 160f, android.graphics.Paint().apply { color = android.graphics.Color.rgb(250, 210, 90) })
            drawRect(0f, 560f, 1200f, 800f, android.graphics.Paint().apply { color = android.graphics.Color.rgb(60, 140, 80) })
        }
        return File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "sample.png").apply { outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun imageEditorDark() = samplePicture().let { f -> shoot("image-editor-dark", dark) { com.prempoddar.oaf.ui.edit.ImageEditor(com.prempoddar.oaf.io.DocSource.fromFile(f).let { s -> s }, {}) } }

    private fun fakePlayer() = androidx.media3.exoplayer.ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build().apply {
        setMediaItem(androidx.media3.common.MediaItem.Builder().setUri("file:///nothing.mp3")
            .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle("Night Drive").setArtist("Neon Coast")
                .setArtworkData(javaClass.classLoader!!.getResourceAsStream("media/cover.jpg")!!.readBytes(), androidx.media3.common.MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()).build())
    }

    @Test fun audioPlayerDark() = shoot("audio-dark", dark) {
        val p = androidx.compose.runtime.remember { fakePlayer() }
        com.prempoddar.oaf.ui.viewers.AudioPlayer(com.prempoddar.oaf.media.rememberPlayerState(p), com.prempoddar.oaf.io.DocSource.fromFile(File("song.mp3")), {}, {})
    }

    @Test fun audioPlayerLight() = shoot("audio-light", light) {
        val p = androidx.compose.runtime.remember { fakePlayer() }
        com.prempoddar.oaf.ui.viewers.AudioPlayer(com.prempoddar.oaf.media.rememberPlayerState(p), com.prempoddar.oaf.io.DocSource.fromFile(File("song.mp3")), {}, {})
    }

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun videoPlayer() = shoot("video-land", dark) {
        val p = androidx.compose.runtime.remember { fakePlayer() }
        com.prempoddar.oaf.ui.viewers.VideoPlayer(com.prempoddar.oaf.media.rememberPlayerState(p), com.prempoddar.oaf.io.DocSource.fromFile(File("clip.mp4")), {}, {})
    }

    private fun sampleDocx(): File {
        val w = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        val r = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val parts = linkedMapOf(
            "[Content_Types].xml" to """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="xml" ContentType="application/xml"/></Types>""",
            "_rels/.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="$r/officeDocument" Target="word/document.xml"/></Relationships>""",
            "word/_rels/document.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="$r/styles" Target="styles.xml"/></Relationships>""",
            "word/styles.xml" to """<w:styles xmlns:w="$w"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri"/><w:sz w:val="22"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="160" w:line="259" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>
<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>
<w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:pPr><w:spacing w:after="0"/></w:pPr><w:rPr><w:rFonts w:ascii="Calibri Light"/><w:sz w:val="56"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:pPr><w:spacing w:before="240" w:after="0"/><w:outlineLvl w:val="0"/></w:pPr><w:rPr><w:color w:val="2F5496"/><w:sz w:val="32"/></w:rPr></w:style>
<w:style w:type="table" w:styleId="TableGrid"><w:name w:val="Table Grid"/><w:tblPr><w:tblBorders><w:top w:val="single" w:sz="4"/></w:tblBorders></w:tblPr></w:style></w:styles>""",
            "word/document.xml" to """<w:document xmlns:w="$w"><w:body>
<w:p><w:pPr><w:pStyle w:val="Title"/></w:pPr><w:r><w:t>Quarterly report</w:t></w:r></w:p>
<w:p><w:r><w:t xml:space="preserve">Sales grew steadily through the quarter, helped by the new store and a strong holiday season. </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>Costs stayed flat.</w:t></w:r></w:p>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Highlights</w:t></w:r></w:p>
<w:p><w:pPr><w:ind w:left="720" w:hanging="360"/><w:shd w:val="clear" w:fill="FFF2CC"/></w:pPr><w:r><w:t>A shaded paragraph with a hanging indent that wraps onto a second line to show how the indent works.</w:t></w:r></w:p>
<w:tbl><w:tblPr><w:tblStyle w:val="TableGrid"/></w:tblPr><w:tblGrid><w:gridCol w:w="3000"/><w:gridCol w:w="3000"/><w:gridCol w:w="3000"/></w:tblGrid>
<w:tr><w:tc><w:tcPr><w:shd w:val="clear" w:fill="D9E2F3"/></w:tcPr><w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Region</w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:shd w:val="clear" w:fill="D9E2F3"/></w:tcPr><w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Q3</w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:shd w:val="clear" w:fill="D9E2F3"/></w:tcPr><w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Q4</w:t></w:r></w:p></w:tc></w:tr>
<w:tr><w:tc><w:p><w:r><w:t>North</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>120</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>140</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
<w:p><w:r><w:br w:type="page"/></w:r></w:p>
<w:p><w:r><w:t>Second page.</w:t></w:r></w:p>
<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body></w:document>""",
        )
        val f = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "report.docx")
        java.util.zip.ZipOutputStream(f.outputStream()).use { z -> parts.forEach { (k, v) -> z.putNextEntry(java.util.zip.ZipEntry(k)); z.write(v.toByteArray()); z.closeEntry() } }
        return f
    }

    @Test fun docPageView() = sampleDocx().let { f -> shoot("doc-page", light) { com.prempoddar.oaf.ui.viewers.DocScreen(com.prempoddar.oaf.io.DocSource.fromFile(f).detect(ApplicationProvider.getApplicationContext())) {} } }

    private fun fixture(name: String): File {
        val f = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, name.substringAfterLast('/'))
        javaClass.classLoader!!.getResourceAsStream(name)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
        return f
    }

    private fun samplePpt(): File {
        val f = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "old.ppt")
        org.apache.poi.hslf.usermodel.HSLFSlideShow().use { show ->
            val s1 = show.createSlide()
            s1.addTitle().setText("Old deck")
            val box = s1.createTextBox(); box.setText("First point\rSecond point")
            show.createSlide().addTitle().setText("Second slide")
            f.outputStream().use { show.write(it) }
        }
        return f
    }

    private fun openDeck(f: File) = com.prempoddar.oaf.io.DocSource.fromFile(f).detect(ApplicationProvider.getApplicationContext())

    @Test fun slidesPptx() = fixture("decks/sample.pptx").let { f -> shoot("slides-pptx", light) { com.prempoddar.oaf.ui.viewers.SlidesScreen(openDeck(f)) {} } }
    @Test fun slidesStyled() = fixture("decks/styled.pptx").let { f -> shoot("slides-styled", dark) { com.prempoddar.oaf.ui.viewers.SlidesScreen(openDeck(f)) {} } }
    @Test fun slidesPicnic() = fixture("decks/picnic.pptx").let { f -> shoot("slides-picnic", dark) { com.prempoddar.oaf.ui.viewers.SlidesScreen(openDeck(f)) {} } }
    @Test fun slidesPicnicLight() = fixture("decks/picnic.pptx").let { f -> shoot("slides-picnic-light", light) { com.prempoddar.oaf.ui.viewers.SlidesScreen(openDeck(f)) {} } }
    @Test fun slidesPpt() = samplePpt().let { f -> shoot("slides-ppt", dark) { com.prempoddar.oaf.ui.viewers.SlidesScreen(openDeck(f)) {} } }

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun homeLandscape() = shoot("home-land", light) { FilesHome({}, {}) }
}
