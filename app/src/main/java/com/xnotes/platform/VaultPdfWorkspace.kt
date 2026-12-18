package com.xnotes.platform

import com.xnotes.core.crypt.Vault
import java.io.Closeable
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Private, process-owned files for seekable vault PDF sources. The caller must keep a lease
 * until every renderer, job and native handle using the files has closed.
 */
internal class VaultPdfWorkspace(
    private val directory: File,
    private val authorized: (String, Long) -> Boolean,
    private val maxBytes: Long = 1024L * 1024 * 1024,
    private val cleanup: Executor = cleanupExecutor,
) : Closeable {
    private val owner: Owner
    private var closed = false
    private var sessions = 0

    init {
        require(maxBytes > 0)
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create the PDF workspace." }
        owner = acquire(directory)
        // Only the process holding the lock may remove abandoned session directories.
        try {
            val files = checkNotNull(directory.listFiles()) { "Cannot inspect the PDF workspace." }
            for (file in files.filter { it.name.startsWith("session-") }) {
                check(removeTree(file)) { "Cannot remove an abandoned private PDF session." }
            }
        } catch (e: Throwable) {
            try {
                owner.close()
            } catch (close: Throwable) {
                e.addSuppressed(close)
            }
            throw e
        }
    }

    /** Reads through authenticated EOF before making a source available to a caller. */
    fun open(root: String, generation: Long, vault: Vault, source: InputStream): Lease {
        reserve(root, generation)
        var folder: File? = null
        try {
            folder = Files.createTempDirectory(directory.toPath(), "session-").toFile()
            val file = File(folder, "source.pdf")
            val borrowed = object : FilterInputStream(source) {
                override fun read(): Int {
                    check(authorized(root, generation)) { "The vault is locked." }
                    return `in`.read().also { check(authorized(root, generation)) { "The vault is locked." } }
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    check(authorized(root, generation)) { "The vault is locked." }
                    return `in`.read(b, off, len).also {
                        check(len == 0 || it != 0) { "The PDF source returned an empty read." }
                        check(authorized(root, generation)) { "The vault is locked." }
                    }
                }
                override fun close() = Unit
            }
            vault.unlockingStream(borrowed).use { plain ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    try {
                        while (true) {
                            check(authorized(root, generation)) { "The vault is locked." }
                            val n = plain.read(buffer)
                            check(authorized(root, generation)) { "The vault is locked." }
                            if (n < 0) break
                            check(n > 0 && n.toLong() <= maxBytes - total) { "The PDF exceeds the workspace limit." }
                            output.write(buffer, 0, n)
                            total += n
                        }
                    } finally {
                        buffer.fill(0)
                    }
                }
            }
            val header = ByteArray(5)
            file.inputStream().use { input ->
                java.io.DataInputStream(input).readFully(header)
            }
            check(header.contentEquals("%PDF-".toByteArray())) { "The locked file is not a PDF." }
            check(authorized(root, generation)) { "The vault is locked." }
            return Lease(Session(root, generation, folder, file))
        } catch (e: Throwable) {
            try {
                if (folder != null && !removeTree(folder)) {
                    e.addSuppressed(IllegalStateException("Cannot remove the private PDF session."))
                }
            } finally {
                synchronized(this) { sessions-- }
            }
            throw e
        }
    }

    /**
     * Restores an authenticated editor bundle into a scoped private workspace.
     * [write] must finish authentication before returning. No lease is published
     * if copying fails or the session is revoked.
     */
    fun restoreBundle(root: String, generation: Long, write: (OutputStream) -> Unit): Lease {
        reserve(root, generation)
        var folder: File? = null
        try {
            folder = Files.createTempDirectory(directory.toPath(), "session-").toFile()
            val file = File(folder, "source.xnote")
            file.outputStream().use { disk ->
                var size = 0L
                val output = object : OutputStream() {
                    override fun write(b: Int) {
                        check(authorized(root, generation)) { "The vault is locked." }
                        check(size < maxBytes) { "The PDF snapshot exceeds the workspace limit." }
                        disk.write(b)
                        size++
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        check(authorized(root, generation)) { "The vault is locked." }
                        check(len.toLong() <= maxBytes - size) { "The PDF snapshot exceeds the workspace limit." }
                        disk.write(b, off, len)
                        size += len
                    }
                    override fun flush() = disk.flush()
                    override fun close() = flush()
                }
                write(output)
            }
            check(authorized(root, generation)) { "The vault is locked." }
            return Lease(Session(root, generation, folder, file))
        } catch (e: Throwable) {
            try {
                if (folder != null && !removeTree(folder)) {
                    e.addSuppressed(IllegalStateException("Cannot remove the private PDF session."))
                }
            } finally {
                synchronized(this) { sessions-- }
            }
            throw e
        }
    }

    // Reserve ownership before doing IO so close cannot release the process lock mid-open.
    @Synchronized
    private fun reserve(root: String, generation: Long) {
        check(!closed && authorized(root, generation)) { "The vault is locked." }
        sessions++
    }

    private fun dispose(session: Session) {
        // Keep the process lock until deletion has finished. Close may run on the UI thread.
        cleanup.execute {
            try {
                if (!removeTree(session.folder)) {
                    // Startup retries removal while holding the process lock.
                    java.util.logging.Logger.getLogger("VaultPdfWorkspace")
                        .warning("Could not remove a private PDF session.")
                }
            } finally {
                synchronized(this) { sessions-- }
            }
        }
    }

    internal inner class Session(val root: String, val generation: Long, val folder: File, val file: File) {
        var references = 1
    }

    /** Each retained lease must be closed independently after its consumer has finished. */
    inner class Lease internal constructor(private val session: Session) : Closeable {
        private var released = false

        val source: File get() = synchronized(this@VaultPdfWorkspace) {
            checkAccess()
            session.file
        }

        val assets: File get() = synchronized(this@VaultPdfWorkspace) {
            checkAccess()
            File(session.folder, "assets").also {
                check(it.isDirectory || it.mkdirs()) { "Cannot create PDF assets directory." }
            }
        }

        /** Allows a renderer to use only the source or an extracted asset in this session. */
        fun owns(file: File): Boolean = synchronized(this@VaultPdfWorkspace) {
            checkAccess()
            val path = file.canonicalPath
            path == session.file.canonicalPath ||
                path.startsWith(File(session.folder, "assets").canonicalPath + File.separator)
        }

        /** Native work checks this before admitting another operation. */
        fun isAvailable(): Boolean = synchronized(this@VaultPdfWorkspace) {
            !released && authorized(session.root, session.generation)
        }

        fun retain(): Lease = synchronized(this@VaultPdfWorkspace) {
            checkAccess()
            session.references++
            Lease(session)
        }

        private fun checkAccess() {
            check(!released && authorized(session.root, session.generation)) { "The PDF lease is no longer available." }
        }

        override fun close() {
            val last = synchronized(this@VaultPdfWorkspace) {
                if (released) return
                released = true
                session.references--
                session.references == 0
            }
            if (last) dispose(session)
        }
    }

    /** A workspace may close only after its consumers have released all leases. */
    @Synchronized
    override fun close() {
        if (closed) return
        check(sessions == 0) { "PDF leases are still active." }
        closed = true
        owner.close()
    }

    private class Owner(
        private val path: String,
        private val file: RandomAccessFile,
        private val lock: FileLock,
    ) : Closeable {
        override fun close() {
            try {
                try {
                    lock.release()
                } finally {
                    file.close()
                }
            } finally {
                synchronized(owners) { owners.remove(path) }
            }
        }
    }

    private companion object {
        val cleanupExecutor: Executor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "vault-pdf-cleanup").apply { isDaemon = true }
        }

        // Opening and closing another channel to the same file can release a process's locks.
        val owners = mutableSetOf<String>()

        fun acquire(directory: File): Owner = synchronized(owners) {
            val path = directory.canonicalPath
            check(owners.add(path)) { "The PDF workspace is in use." }
            try {
                val file = RandomAccessFile(File(directory, ".owner"), "rw")
                try {
                    val lock = file.channel.tryLock() ?: error("The PDF workspace is in use.")
                    Owner(path, file, lock)
                } catch (e: Throwable) {
                    file.close()
                    throw e
                }
            } catch (e: Throwable) {
                owners.remove(path)
                throw e
            }
        }
    }

    private fun removeTree(file: File): Boolean {
        // Never follow links created inside a workspace.
        if (Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            val children = file.listFiles() ?: return false
            for (child in children) if (!removeTree(child)) return false
        }
        return file.delete() || !Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)
    }
}
