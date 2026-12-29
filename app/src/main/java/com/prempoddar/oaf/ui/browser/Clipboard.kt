package com.prempoddar.oaf.ui.browser

import android.content.Context
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.R
import com.prempoddar.oaf.files.Clip
import com.prempoddar.oaf.files.ClipMode
import com.prempoddar.oaf.files.Transfer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Cut, copy and paste for the whole app, so a clip survives moving between folders, categories
 * and search. Also runs any long file job with a progress bar that every screen shows.
 */
class Clipboard {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _clip = MutableStateFlow<Clip?>(null)
    val clip: StateFlow<Clip?> = _clip.asStateFlow()

    data class Job(val label: String, val progress: Transfer.Progress? = null)
    private val _job = MutableStateFlow<Job?>(null)
    /** The file job running now, if any. */
    val job: StateFlow<Job?> = _job.asStateFlow()

    /** A name clash waiting for the user's choice. */
    class Question(val existing: File, val answer: CompletableDeferred<Pair<Transfer.Resolution, Boolean>>)
    private val _question = MutableStateFlow<Question?>(null)
    val question: StateFlow<Question?> = _question.asStateFlow()

    /** Bumped after every job so open folders reload. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private var running: kotlinx.coroutines.Job? = null
    // A cancelled job whose blocking work is still unwinding is still busy: starting another
    // job then would run two file jobs at once. Cleared only when the work really ends.
    @Volatile private var busy = false
    // Blocking loops don't notice coroutine cancellation; the progress callback checks this.
    @Volatile private var cancelRequested = false

    fun copy(files: List<File>) { _clip.value = Clip(ClipMode.COPY, files) }
    fun cut(files: List<File>) { _clip.value = Clip(ClipMode.CUT, files) }
    fun clear() { _clip.value = null }

    fun paste(into: File, context: Context, onError: (String) -> Unit) {
        val clip = _clip.value ?: return
        val transfer = Transfer(
            ask = { existing ->
                val q = Question(existing, CompletableDeferred())
                _question.value = q
                try { q.answer.await() } finally { _question.value = null }
            },
            discard = { AppGraph.bin.delete(it) },
        )
        run(context.getString(if (clip.mode == ClipMode.COPY) R.string.browser_copying_job else R.string.browser_moving_job), onError, context = context) {
            transfer.run(clip, into) { p ->
                if (cancelRequested) throw CancellationException()
                _job.value = Job(_job.value?.label ?: "", p)
            }
            // Only clear the clip that was pasted; a newer copy made meanwhile stays.
            if (clip.mode == ClipMode.CUT && _clip.value === clip) _clip.value = null
        }
    }

    /** Runs [block] off the main thread with the shared progress bar. [onDone] runs on the main
     *  thread after a successful job, once the bar is clear, so it can start another job.
     *  Returns false when another job is running and this one was turned away, so callers
     *  don't clear a selection for work that never started. */
    @Synchronized fun run(label: String, onError: (String) -> Unit, onDone: () -> Unit = {}, context: Context, block: suspend () -> Unit): Boolean {
        if (busy) {
            onError(context.getString(R.string.browser_wait_for_job, _job.value?.label.orEmpty()))
            return false
        }
        busy = true
        cancelRequested = false
        _job.value = Job(label)
        running = scope.launch {
            var ok = false
            try {
                block()
                // A blocking loop may finish despite a cancel; that isn't a success to report.
                ok = !cancelRequested
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val res = when (e) {
                    is com.prempoddar.oaf.files.FileOps.Conflict -> e.messageRes to e.messageArgs
                    is com.prempoddar.oaf.archive.ArchiveException -> e.messageRes to e.messageArgs
                    else -> 0 to emptyList<Any>()
                }
                val message = if (res.first != 0) context.getString(res.first, *res.second.toTypedArray())
                    else e.message ?: context.getString(R.string.browser_that_didnt_work)
                launch(Dispatchers.Main) { onError(message) }
            } finally {
                busy = false
                _job.value = null
                _changes.value++
                if (ok) launch(Dispatchers.Main) { onDone() }
            }
        }
        return true
    }

    fun cancel() {
        cancelRequested = true
        running?.cancel()
        _question.value?.answer?.cancel()
    }

    /** Tells open folders to reload after a change made elsewhere. */
    fun changed() { _changes.value++ }
}
