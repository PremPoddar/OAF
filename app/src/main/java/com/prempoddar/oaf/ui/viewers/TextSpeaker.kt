package com.prempoddar.oaf.ui.viewers

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

private val SPACES = Regex("\\s+")
private val SENTENCE_END = Regex("(?<=[.!?])\\s+")

/** Splits [text] into speakable pieces no longer than [maxChars], preferring sentence, then word, boundaries. */
fun speechChunks(text: String, maxChars: Int = 4000): List<String> {
    val limit = maxChars.coerceAtLeast(1)
    val clean = text.trim().replace(SPACES, " ")
    if (clean.isEmpty()) return emptyList()
    if (clean.length <= limit) return listOf(clean)

    val chunks = ArrayList<String>()
    val current = StringBuilder()
    fun flush() {
        if (current.isNotEmpty()) {
            chunks += current.toString()
            current.clear()
        }
    }
    fun append(part: String) {
        if (current.isEmpty()) {
            current.append(part)
        } else if (current.length + 1 + part.length <= limit) {
            current.append(' ').append(part)
        } else {
            flush()
            current.append(part)
        }
    }

    for (sentence in clean.split(SENTENCE_END)) {
        if (sentence.length <= limit) {
            append(sentence)
            continue
        }
        for (word in sentence.split(' ')) {
            if (word.length <= limit) {
                append(word)
                continue
            }
            flush()
            var at = 0
            while (at < word.length) {
                val end = minOf(at + limit, word.length)
                chunks += word.substring(at, end)
                at = end
            }
        }
    }
    flush()
    return chunks
}

private val DROPPED_HTML = Regex("""(?is)<(script|style|head|title|svg)[^>]*>.*?</\1>""")
private val BLOCK_HTML = Regex("""(?i)</?(p|div|br|li|tr|h[1-6]|section|article|blockquote|pre)[^>]*>""")
private val ANY_HTML_TAG = Regex("""(?s)<[^>]*>""")
private val HTML_ENTITY = Regex("""&(#x?[0-9a-fA-F]+|[a-zA-Z]+);""")
private val INLINE_SPACE = Regex("""[ \t\u000B\f\r]+""")

/** Plain text out of an EPUB chapter's XHTML, keeping paragraph breaks. */
fun htmlToText(html: String): String {
    val raw = ANY_HTML_TAG.replace(BLOCK_HTML.replace(DROPPED_HTML.replace(html, " "), "\n"), "")
    val decoded = HTML_ENTITY.replace(raw) { m ->
        val e = m.groupValues[1]
        when {
            e.equals("nbsp", ignoreCase = true) -> " "
            e.equals("amp", ignoreCase = true) -> "&"
            e.equals("lt", ignoreCase = true) -> "<"
            e.equals("gt", ignoreCase = true) -> ">"
            e.equals("quot", ignoreCase = true) -> "\""
            e.equals("apos", ignoreCase = true) -> "'"
            e.startsWith("#x", ignoreCase = true) -> e.drop(2).toIntOrNull(16)?.let(::codePoint) ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let(::codePoint) ?: m.value
            else -> m.value
        }
    }
    return decoded.lines().map { it.replace(INLINE_SPACE, " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}

private fun codePoint(cp: Int): String? = if (cp in 0..0x10FFFF) runCatching { String(Character.toChars(cp)) }.getOrNull() else null

/** Reads text aloud with Android's own TextToSpeech, one bounded chunk at a time. */
class TextSpeaker(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var chunks: List<String> = emptyList()
    private var nextIndex = 0
    private var pending: List<String>? = null
    private var epoch = 0
    private var activeId: String? = null

    var speaking by mutableStateOf(false)
        private set

    private fun initEngine() {
        if (tts != null) return
        tts = TextToSpeech(app) { status ->
            main.post {
                val t = tts ?: return@post
                if (status != TextToSpeech.SUCCESS) {
                    runCatching { t.shutdown() }
                    tts = null
                    speaking = false
                    pending = null
                    return@post
                }
                ready = true
                val lang = runCatching { t.setLanguage(Locale.getDefault()) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                    runCatching { t.setLanguage(Locale.US) }
                }
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        main.post { if (speaking && utteranceId == activeId) speakNext() }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        main.post { if (utteranceId == activeId) stop() }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        main.post { if (utteranceId == activeId) stop() }
                    }
                })
                pending?.let { parts -> pending = null; start(parts) }
            }
        }
    }

    private fun start(parts: List<String>) {
        chunks = parts
        nextIndex = 0
        epoch++
        speakNext()
    }

    private fun speakNext() {
        if (nextIndex >= chunks.size) {
            speaking = false
            chunks = emptyList()
            activeId = null
            return
        }
        val t = tts
        if (t == null) {
            speaking = false
            return
        }
        val i = nextIndex++
        val id = "oaf-$epoch-$i"
        activeId = id
        @Suppress("DEPRECATION")
        val ok = t.speak(chunks[i], TextToSpeech.QUEUE_FLUSH, null, id)
        if (ok != TextToSpeech.SUCCESS) stop()
    }

    fun speak(text: String) {
        val parts = speechChunks(text)
        if (parts.isEmpty()) return
        stop()
        speaking = true
        if (ready && tts != null) start(parts) else {
            pending = parts
            initEngine()
        }
    }

    fun stop() {
        speaking = false
        chunks = emptyList()
        pending = null
        activeId = null
        runCatching { tts?.stop() }
    }

    fun toggle(text: String) {
        if (speaking) stop() else speak(text)
    }

    fun shutdown() {
        stop()
        ready = false
        runCatching { tts?.shutdown() }
        tts = null
    }
}

@Composable
fun rememberTextSpeaker(): TextSpeaker {
    val context = LocalContext.current
    val speaker = remember { TextSpeaker(context) }
    DisposableEffect(speaker) { onDispose { speaker.shutdown() } }
    return speaker
}
