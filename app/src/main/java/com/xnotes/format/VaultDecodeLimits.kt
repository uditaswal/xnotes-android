package com.xnotes.format

import java.io.FilterInputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** Limits for untrusted bundles opened inside a vault. Ordinary note reads are unchanged. */
internal class VaultDecodeLimits(
    val isCurrent: () -> Boolean,
    val compressed: Long = 512L * 1024 * 1024,
    val expanded: Long = 2L * 1024 * 1024 * 1024,
    val asset: Long = 1024L * 1024 * 1024,
    val manifest: Long = 64L * 1024 * 1024,
    val text: Long = 8L * 1024 * 1024,
    val entries: Int = 16_384,
    val extracted: Int = 4096,
) {
    fun checkCurrent() {
        check(isCurrent()) { "The vault session has ended." }
    }

    fun entryLimit(name: String): Long = when (name) {
        "manifest.json" -> manifest
        "flow.xml", "markups.xfdf" -> text
        else -> if (name.startsWith("templates/")) 1024L * 1024 else asset
    }
}

/** Counts bytes even in skipped entries and checks authorization during inflation. */
internal class VaultDecodeZip(input: InputStream, private val limits: VaultDecodeLimits) :
    ZipInputStream(object : FilterInputStream(input) {
        private var count = 0L
        override fun read(): Int {
            limits.checkCurrent()
            return `in`.read().also {
                if (it >= 0) {
                    check(count < limits.compressed) { "The vault bundle is too large." }
                    count++
                }
            }
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            limits.checkCurrent()
            return `in`.read(b, off, len).also {
                check(len == 0 || it != 0) { "The bundle stream stopped." }
                if (it > 0) {
                    check(it.toLong() <= limits.compressed - count) { "The vault bundle is too large." }
                    count += it
                }
            }
        }
    }) {
    private val names = HashSet<String>()
    private var entrySize = 0L
    private var total = 0L
    private var limit = 0L
    private var files = 0
    private var templateBytes = 0L
    private var template = false

    override fun getNextEntry(): ZipEntry? {
        limits.checkCurrent()
        val entry = super.getNextEntry() ?: return null
        val name = entry.name
        check(names.size < limits.entries && name.isNotEmpty() && name.length <= 512 &&
            !name.startsWith("/") && !name.contains('\\') &&
            name.split('/').none { it == ".." } && names.add(name)
        ) { "Invalid vault bundle entry." }
        entrySize = 0
        limit = limits.entryLimit(name)
        template = name.startsWith("templates/")
        return entry
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        limits.checkCurrent()
        return super.read(b, off, len).also { n ->
            check(len == 0 || n != 0) { "The vault bundle stopped." }
            if (n > 0) {
                check(n.toLong() <= limit - entrySize && n.toLong() <= limits.expanded - total) {
                    "The vault bundle exceeds the expansion limit."
                }
                if (template) {
                    check(n.toLong() <= limits.text - templateBytes) { "The vault templates are too large." }
                    templateBytes += n
                }
                entrySize += n
                total += n
            }
        }
    }

    override fun closeEntry() {
        // ZipInputStream drains through read(), so skipped entries have the same limits.
        super.closeEntry()
    }

    fun newAsset(prefix: String, suffix: String?, directory: java.io.File): java.io.File {
        limits.checkCurrent()
        check(files < limits.extracted) { "The vault bundle contains too many assets." }
        files++
        return java.io.File.createTempFile(prefix, suffix, directory)
    }
}

/** Rejects XML declarations that can load entities and bounds DOM size before decoding. */
internal fun validateVaultXml(bytes: ByteArray, limits: VaultDecodeLimits) {
    limits.checkCurrent()
    check(bytes.size.toLong() <= limits.text) { "The vault XML is too large." }
    val text = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()
    val encoding = Regex("""(?i)^\uFEFF?\s*<\?xml\b[^?]*\bencoding\s*=\s*['"]([^'"]+)['"]""")
        .find(text)?.groupValues?.get(1)
    check(encoding == null || encoding.equals("UTF-8", ignoreCase = true)) { "The vault XML must use UTF-8." }
    check('\u0000' !in text && !text.contains("<!DOCTYPE") && !text.contains("<!ENTITY")) {
        "The vault XML contains a document type."
    }
    val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
    val handler = object : DefaultHandler() {
        var depth = 0
        var elements = 0
        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: org.xml.sax.Attributes?) {
            limits.checkCurrent()
            depth++
            elements++
            if (depth > 64 || elements > 100_000 || (attributes?.length ?: 0) > 256) {
                throw SAXException("Vault XML exceeds the structure limit.")
            }
        }
        override fun endElement(uri: String?, localName: String?, qName: String?) { depth-- }
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
            throw SAXException("External entities are not allowed.")
        }
    }
    parser.parse(InputSource(StringReader(text)), handler)
    limits.checkCurrent()
}
