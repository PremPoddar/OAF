package com.prempoddar.oaf.files

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ContentSearchTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(name: String, vararg entries: Pair<String, String>) = File(tmp.root, name).also { f ->
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }

    @Test fun findsWordsInsideDocumentsSheetsSlidesAndText() = runBlocking {
        zip("letter.docx", "word/document.xml" to "<w:document><w:body><w:p><w:r><w:t>Dear Asha, the invoice number is INV-2047.</w:t></w:r></w:p></w:body></w:document>")
        zip("budget.xlsx", "xl/sharedStrings.xml" to "<sst><si><t>Groceries</t></si><si><t>Rent &amp; bills</t></si></sst>")
        zip("talk.pptx", "ppt/slides/slide1.xml" to "<p:sld><a:t>Quarterly roadmap</a:t></p:sld>")
        File(tmp.newFolder("notes"), "todo.md").writeText("- call the plumber about the leak")
        File(tmp.root, "photo.jpg").writeBytes(ByteArray(100) { 0 })

        fun names(q: String) = runBlocking { ContentSearch.search(tmp.root, q, showHidden = false).map { it.file.name } }
        assertThat(names("inv-2047")).containsExactly("letter.docx")
        assertThat(names("rent & bills")).containsExactly("budget.xlsx")
        assertThat(names("roadmap")).containsExactly("talk.pptx")
        assertThat(names("plumber")).containsExactly("todo.md")
        assertThat(names("zzzz")).isEmpty()
    }

    @Test fun progressCountsFilesAndHitsArriveBeforeTheEnd() = runBlocking {
        repeat(5) { i -> File(tmp.root, "note$i.txt").writeText(if (i == 2) "the hidden word" else "nothing here") }
        val progress = java.util.concurrent.CopyOnWriteArrayList<Pair<Int, Int>>()
        val seenBeforeEnd = java.util.concurrent.atomic.AtomicInteger(-1)
        var finalProgress = 0 to 0
        val hits = ContentSearch.search(
            tmp.root, "hidden", showHidden = false,
            onHit = { seenBeforeEnd.compareAndSet(-1, progress.size) },
            onProgress = { looked, total -> progress += looked to total; finalProgress = looked to total },
        )
        assertThat(hits.map { it.file.name }).containsExactly("note2.txt")
        assertThat(progress.first()).isEqualTo(0 to 5)
        assertThat(finalProgress).isEqualTo(5 to 5)
        assertThat(progress.map { it.first }).isInOrder()
        assertThat(seenBeforeEnd.get()).isAtLeast(0)
        assertThat(seenBeforeEnd.get()).isLessThan(progress.size)
    }

    @Test fun cancellingBeforeWorkStartsStopsTheSearch() = runBlocking {
        repeat(10) { i -> File(tmp.root, "file$i.txt").writeText("the quiet word") }
        val calls = java.util.concurrent.atomic.AtomicInteger(0)
        lateinit var job: kotlinx.coroutines.Job
        job = launch(kotlinx.coroutines.Dispatchers.Default, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            ContentSearch.search(tmp.root, "quiet", showHidden = false, onProgress = { _, _ ->
                if (calls.incrementAndGet() == 1) job.cancel()
            })
        }
        job.start()
        job.join()
        assertThat(calls.get()).isEqualTo(1)
    }

    @Test fun snippetsShowTheWordsAround() {
        val s = ContentSearch.snippet("x".repeat(100) + " the quick brown fox jumps over the lazy dog " + "y".repeat(100), "brown fox")!!
        assertThat(s).contains("quick brown fox jumps")
        assertThat(s).startsWith("…")
    }
}
