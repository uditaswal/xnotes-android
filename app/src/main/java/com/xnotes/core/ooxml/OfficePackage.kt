package com.xnotes.core.ooxml

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.StringReader
import java.io.Writer
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

internal const val OFFICE_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
internal const val CONTENT_TYPES = "http://schemas.openxmlformats.org/package/2006/content-types"

/** The parts of an Office zip. XML parts are always kept; [binary] picks other parts to keep, such as images. */
internal class OfficePackage(input: InputStream, binary: (String) -> Boolean = { false }) {
    private val parts = mutableMapOf<String, ByteArray>()
    private val blobs = mutableMapOf<String, ByteArray>()

    init {
        ZipInputStream(input).use { zip ->
            var total = 0
            var entries = 0
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= 4096) { "Too many Office package parts" }
                val xmlPart = !entry.isDirectory && (entry.name.endsWith(".xml") || entry.name.endsWith(".rels"))
                val blob = !entry.isDirectory && !xmlPart && binary(entry.name)
                val body = if (xmlPart || blob) ByteArrayOutputStream() else null
                while (true) {
                    val size = zip.read(buffer)
                    if (size < 0) break
                    total += size
                    require(total <= 96 * 1024 * 1024) { "Office package is too large" }
                    if (body != null) {
                        require(body.size() + size <= (if (blob) MAX_BLOB else 32 * 1024 * 1024)) { "Office part is too large" }
                        body.write(buffer, 0, size)
                    }
                }
                if (body != null) require((if (blob) blobs else parts).put(entry.name, body.toByteArray()) == null)
            }
        }
    }

    /** A kept non-XML part, such as an image, or null. */
    fun blob(path: String): ByteArray? = blobs[path]

    fun parse(
        path: String,
        start: (String, Attributes) -> Unit,
        end: (String, String) -> Unit = { _, _ -> },
        capture: (String) -> Boolean = { false },
    ): Boolean {
        val bytes = parts[path] ?: return false
        val encoding = when {
            bytes.size < 2 -> Charsets.UTF_8
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            bytes[0] == 0.toByte() -> Charsets.UTF_16BE
            bytes[1] == 0.toByte() -> Charsets.UTF_16LE
            else -> Charsets.UTF_8
        }
        val xml = bytes.toString(encoding).removePrefix("\uFEFF")
        require(!xml.contains("<!DOCTYPE", ignoreCase = true)) { "DTD is unsupported" }
        val handler = object : DefaultHandler() {
            var depth = 0
            var textDepth = 0
            val text = StringBuilder()
            override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                require(++depth <= 128) { "Office XML is nested too deeply" }
                start(localName, attributes)
                if (capture(localName) && textDepth == 0) textDepth = depth
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (textDepth != 0) text.append(ch, start, length)
            }
            override fun endElement(uri: String, localName: String, qName: String) {
                if (textDepth == depth) {
                    end(localName, text.toString())
                    text.clear()
                    textDepth = 0
                } else end(localName, "")
                depth--
            }
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
        }
        SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            .newSAXParser().parse(InputSource(StringReader(xml)), handler)
        return true
    }

    private companion object { const val MAX_BLOB = 16 * 1024 * 1024 }

    data class Relationship(val type: String, val path: String)

    fun relationships(source: String = ""): Map<String, Relationship> = buildMap {
        val directory = source.substringBeforeLast('/', "")
        val filename = source.substringAfterLast('/')
        val prefix = if (directory.isEmpty()) "" else "$directory/"
        val relationships = "${prefix}_rels/$filename.rels"
        parse(relationships, start = { tag, attrs ->
            if (tag == "Relationship" && !attrs.attr("TargetMode").equals("External", true)) {
                val id = attrs.attr("Id")
                val target = attrs.attr("Target")
                val type = attrs.attr("Type")
                if (id != null && target != null && type != null) {
                    val absolute = if (target.startsWith('/')) target.drop(1) else prefix + target
                    normalize(absolute)?.let { put(id, Relationship(type.substringAfterLast('/'), it)) }
                }
            }
        })
    }

    private fun normalize(path: String): String? {
        val parts = ArrayDeque<String>()
        for (segment in path.split('/')) when (segment) {
            "", "." -> Unit
            ".." -> if (parts.removeLastOrNull() == null) return null
            else -> parts.add(segment)
        }
        return parts.joinToString("/")
    }
}

internal fun Attributes.attr(name: String): String? =
    (0 until length).firstOrNull { getLocalName(it) == name }?.let { getValue(it) }

internal class OfficeZip(output: OutputStream) : AutoCloseable {
    private val zip = ZipOutputStream(output)
    private val writer = OutputStreamWriter(zip, Charsets.UTF_8)

    fun part(path: String, write: Writer.() -> Unit) {
        zip.putNextEntry(ZipEntry(path))
        writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        write(writer)
        writer.flush()
        zip.closeEntry()
    }

    fun relationships(path: String, links: List<Triple<String, String, String>>) = part(path) {
        append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        for ((id, type, target) in links) {
            append("<Relationship Id=\"$id\" Type=\"$OFFICE_REL/$type\" Target=\"$target\"/>")
        }
        append("</Relationships>")
    }

    /** Adds a part that is not XML, such as an image. Call it between [part] calls, never inside one. */
    fun binary(path: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(bytes)
        zip.closeEntry()
    }

    fun contentTypes(overrides: Map<String, String>, defaults: Map<String, String> = emptyMap()) = part("[Content_Types].xml") {
        append("<Types xmlns=\"$CONTENT_TYPES\"><Default Extension=\"rels\" ")
        append("ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        for ((extension, type) in defaults) append("<Default Extension=\"$extension\" ContentType=\"$type\"/>")
        for ((path, type) in overrides) append("<Override PartName=\"/$path\" ContentType=\"$type\"/>")
        append("</Types>")
    }

    override fun close() = zip.close()
}

internal fun Appendable.xml(text: String) {
    var index = 0
    while (index < text.length) {
        val char = text[index++]
        when {
            char == '&' -> append("&amp;")
            char == '<' -> append("&lt;")
            char == '>' -> append("&gt;")
            char == '"' -> append("&quot;")
            char == '\r' -> append("&#13;")
            char == '\t' || char == '\n' || char in '\u0020'..'\uD7FF' || char in '\uE000'..'\uFFFD' -> append(char)
            char.isHighSurrogate() && index < text.length && text[index].isLowSurrogate() -> append(char).append(text[index++])
        }
    }
}
