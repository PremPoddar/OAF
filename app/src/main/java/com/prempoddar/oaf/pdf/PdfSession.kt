package com.prempoddar.oaf.pdf

import io.github.artcraftandroid.pdfcraft.core.DocumentInfo
import io.github.artcraftandroid.pdfcraft.core.MobileException
import io.github.artcraftandroid.pdfcraft.core.MobileSession
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.OutputStream

/** What the document's owner allows. Unrestricted documents allow everything. */
data class PdfPermissions(
    val modify: Boolean,
    val annotate: Boolean,
    val fillForms: Boolean,
    val assemble: Boolean,
    val copy: Boolean,
    val print: Boolean,
) {
    companion object {
        val ALL = PdfPermissions(true, true, true, true, true, true)
        fun of(d: DocumentInfo) = PdfPermissions(
            modify = d.readOnlyReason == null,
            annotate = d.allowsAnnotation,
            fillForms = d.allowsFormFilling,
            assemble = d.allowsAssembly,
            copy = d.allowsCopying,
            print = d.allowsPrinting,
        )
    }
}

/** A page as shown, in points (rotation applied). */
data class PageSize(val width: Float, val height: Float)

/**
 * An open PDF being worked on by the Rust engine ([MobileSession]). Every change goes through the
 * engine's tools, which keep one undo history in memory; the original file is only written on save.
 */
class PdfSession private constructor(
    val engine: MobileSession,
    private val password: String?,
    private var info: DocumentInfo,
) : Closeable {

    /** Where a save goes when the document was replaced by an optimized copy. */
    private var saveTarget: File? = null

    val doc: ULong get() = info.id
    val encrypted: Boolean get() = info.encrypted
    val permissions: PdfPermissions get() = PdfPermissions.of(info)

    /** The page sizes in points, as shown. */
    val pages: List<PageSize> get() = document().pages.map { PageSize(it.width, it.height) }

    /** Changes since opening or the last save. */
    var unsaved = 0
        private set

    val file: File
        get() = saveTarget ?: info.path?.let(::File) ?: error("This document has no file yet")

    val canUndo get() = document().undo != null
    val canRedo get() = document().redo != null
    val pageCount get() = document().pages.size

    fun document(): DocumentInfo = engine.document(doc)

    /** Runs a tool against the engine; every call is one undo step. */
    fun mutate(tool: String, args: Map<String, Any?> = emptyMap()) {
        execute(tool, args)
        unsaved++
    }

    fun undo() { if (canUndo) { execute("edit_undo"); unsaved++ } }
    fun redo() { if (canRedo) { execute("edit_redo"); unsaved++ } }

    fun execute(tool: String, args: Map<String, Any?> = emptyMap()): JSONObject {
        // Every tool takes the document; callers only name it when they have more than one.
        val full = if ("doc" in args) args else args + ("doc" to doc.toLong())
        val out = engine.execute(tool, toJson(full).toString())
        return if (out.trimStart().startsWith("{")) JSONObject(out) else JSONObject()
    }

    /**
     * Writes the current state. In place (incremental, keeps signatures) when [out] is null;
     * a full rewrite to [out] otherwise, for copies.
     */
    fun saveTo(out: OutputStream? = null) {
        if (out != null) {
            val tmp = File.createTempFile("oaf-save", ".pdf")
            try {
                execute("doc_save", mapOf("path" to tmp.absolutePath, "full" to true))
                tmp.inputStream().use { it.copyTo(out) }
            } finally {
                tmp.delete()
            }
        } else {
            val dest = saveTarget
            if (dest != null && dest.absolutePath != info.path) {
                execute("doc_save", mapOf("path" to dest.absolutePath, "full" to true))
            } else {
                execute("doc_save")
            }
        }
        unsaved = 0
    }

    /** Continues from the bytes in [other] (an optimized copy), saving back to the same file. */
    fun replaceWith(other: File) {
        val dest = file
        val fresh = engine.open(other.absolutePath, password)
        runCatching { engine.close(doc, true) }
        info = fresh
        saveTarget = dest
        unsaved++
    }

    override fun close() {
        runCatching { engine.close(doc, true) }
    }

    class PasswordNeeded : Exception("This PDF needs a password")

    companion object {
        /** Opens [source]; throws [PasswordNeeded] when it's protected and [password] is missing or wrong. */
        fun open(source: File, password: String? = null): PdfSession {
            val engine = MobileSession()
            val info = try {
                engine.open(source.absolutePath, password)
            } catch (e: MobileException.NeedsPassword) {
                throw PasswordNeeded()
            } catch (e: MobileException.WrongPassword) {
                throw PasswordNeeded()
            }
            return PdfSession(engine, password, info)
        }
    }
}

/** Maps Kotlin values to JSON, as the engine's helpers do. */
fun toJson(value: Any?): Any = when (value) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().apply { for ((k, v) in value) if (v != null) put(k.toString(), toJson(v)) }
    is Iterable<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
    is IntArray -> JSONArray().apply { value.forEach { put(it) } }
    is FloatArray -> JSONArray().apply { value.forEach { put(it.toDouble()) } }
    is DoubleArray -> JSONArray().apply { value.forEach { put(it) } }
    is Array<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
    is Float -> value.toDouble()
    is UInt -> value.toLong()
    is ULong -> value.toLong()
    is Int -> value.toLong()
    else -> value
}