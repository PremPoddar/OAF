package com.prempoddar.oaf.xml

import com.prempoddar.oaf.R
import com.prempoddar.oaf.data.SysText
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/** Small DOM helpers shared by the Office formats. DTDs are refused, so files can't pull in outside entities. */
object Xml {
    /** Per-part and whole-package caps for document containers, against decompression bombs. */
    const val MAX_PART_BYTES = 64L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 256L * 1024 * 1024

    fun tooLarge(): Nothing = error(SysText.get(R.string.sys_doc_part_too_large, "This document is too large to open safely."))

    /** Reads [input] fully, failing as soon as it passes [max] bytes instead of after allocating it all. */
    fun readCapped(input: InputStream, max: Long = MAX_PART_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) tooLarge()
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun parse(data: ByteArray): Document {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = true
        f.isExpandEntityReferences = false
        f.isXIncludeAware = false
        // Fail closed: if DTDs can't be refused, refuse the document rather than parse it unsafely.
        val hardened = runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }.isSuccess ||
            runCatching {
                f.setFeature("http://xml.org/sax/features/external-general-entities", false)
                f.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }.isSuccess
        if (!hardened) error(SysText.get(R.string.sys_doc_part_too_large, "This document is too large to open safely."))
        runCatching { f.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
        runCatching { f.setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "") }
        return f.newDocumentBuilder().parse(InputSource(ByteArrayInputStream(data)))
    }

    fun parse(text: String) = parse(text.toByteArray())

    fun bytes(doc: Document): ByteArray {
        val t = TransformerFactory.newInstance().apply {
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalStylesheet", "") }
        }.newTransformer()
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        t.setOutputProperty(OutputKeys.STANDALONE, "yes")
        doc.xmlStandalone = true
        return ByteArrayOutputStream().also { t.transform(DOMSource(doc), StreamResult(it)) }.toByteArray()
    }
}

fun Element.kids(local: String? = null): List<Element> {
    val out = ArrayList<Element>()
    var n = firstChild
    while (n != null) { if (n.nodeType == Node.ELEMENT_NODE && (local == null || n.localName == local)) out += n as Element; n = n.nextSibling }
    return out
}

fun Element.kid(local: String): Element? {
    var n = firstChild
    while (n != null) { if (n.nodeType == Node.ELEMENT_NODE && n.localName == local) return n as Element; n = n.nextSibling }
    return null
}

/** Every descendant with this local name, in document order. */
fun Element.descendants(local: String): List<Element> {
    val nl = getElementsByTagNameNS("*", local)
    return (0 until nl.length).map { nl.item(it) as Element }
}

fun Document.byTag(local: String): List<Element> = documentElement.descendants(local).let { if (documentElement.localName == local) listOf(documentElement) + it else it }
