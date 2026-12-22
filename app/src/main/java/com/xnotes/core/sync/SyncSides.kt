package com.xnotes.core.sync

import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * The cloud a pass syncs with, by paths under the app's own folder there. Drive is the one there
 * is (`platform.sync.DriveCloud`); the tests run on an in-memory stand-in.
 */
interface Cloud {

    class Revision(val id: String, val md5: String)

    /** Every file and folder under the app's folder, with its path. */
    fun list(): List<RemoteItem>

    /** Whether anything may have changed since the last [list]: true when it cannot tell. */
    fun changed(): Boolean

    /** The file [id] as it is now, given the [path] it is known at, or null when it is gone. */
    fun get(id: String, path: String): RemoteItem?

    /** Sends [source] to [path]: a new revision of [over], or a new file, with its folders made, when that is null. */
    fun upload(path: String, over: String?, source: File, cover: ByteArray?, device: String, progress: (Long) -> Unit, cancelled: () -> Boolean): RemoteItem

    /** Writes the file's content, or that of its [revision], into [out]. */
    fun download(id: String, revision: String?, out: OutputStream, progress: (Long) -> Unit)

    /** Moves the file [id] from [from] to [to], renaming it and making folders as needed. */
    fun move(id: String, from: String, to: String)

    /** Deletes the file [id] for good; one already gone is fine. */
    fun delete(id: String)

    /** The file's revisions, oldest first. */
    fun revisions(id: String): List<Revision>

    /** Deletes one of the file's older revisions; one already gone is fine. */
    fun deleteRevision(id: String, revision: String)

    /** Deletes the folder [id] at [path] when nothing is left in it; true when it went or was gone. */
    fun removeFolder(path: String, id: String): Boolean
}

/** A cloud's refusal. [kind] decides whether the pass goes on to the next note. */
class CloudException(val kind: Kind, message: String) : IOException(message) {
    enum class Kind {
        /** The sign-in is no longer good: nothing goes until the user signs in again. */
        SIGNED_OUT,

        /** The account's storage is full. */
        FULL,

        /** The cloud is busy or down for now: the pass stops and tries again later. */
        BUSY,

        /** The file is not there. */
        GONE,

        /** Refused for this file alone. */
        REFUSED,
    }

    /** Whether the whole pass stops, rather than this one note. */
    val stopsPass: Boolean get() = kind == Kind.SIGNED_OUT || kind == Kind.FULL || kind == Kind.BUSY
}

/** The top folder looked empty while the records say it held notes: a storage read gone wrong, never a reason to delete. */
class UnreadableFolder : IOException("the synced folder reads as empty")

/** An existing or potentially present ignore file could not be read. */
class UnreadableIgnore : IOException("the sync ignore file could not be read")

/** A local attachment move was interrupted and requires review before sync can resume. */
class InterruptedAttachmentMove(val folder: String) : IOException("an attachment move was interrupted")

/** A pass stopped between notes, as Wi-Fi only asked. */
class Stopped : IOException("sync stopped")

/** A vault file could not be safely synchronized; protected notes must wait. */
class VaultMetadataBlocked : IOException("vault metadata could not sync safely")

/** The local folder a pass syncs, by paths relative to its top. */
interface Folder {

    /** What a scan found; [unread] folders could not be listed, and [empty] says the top folder listed nothing at all. */
    class Scan(
        val items: List<LocalItem>, val unread: List<String> = emptyList(), val empty: Boolean = false,
        val protectedPaths: Set<String> = emptySet(), val interruptedMoves: List<String> = emptyList(),
    ) {
        val byKey: Map<String, LocalItem> = items.associateBy { SyncPaths.key(it.path) }
    }

    /** A file copied aside whole, with the hash of exactly those bytes. */
    class Snap(val md5: String, val size: Long, val modified: Long, val vaultProtected: Boolean = false, val localMd5: String = "")

    /** Local state after authenticating and restoring an encrypted attachment. */
    class Restored(val localMd5: String, val size: Long, val modified: Long)

    /** Every item sync cares about under the top folder. */
    fun scan(): Scan

    fun md5(path: String): String?

    /** Changes before a local lock operation can change attachment ownership. */
    fun protectionEpoch(): Long = 0L

    /** Whether the local file is sealed, or null when its protection cannot be read. */
    fun vaultProtected(path: String): Boolean? = null

    /** Whether [remoteFile] belongs to the same vault as this device's metadata. */
    fun vaultMetadataCompatible(path: String, remoteFile: File): Boolean = false

    /** Whether a downloaded linked file matches local note and folder protection. */
    fun linkedFileCompatible(path: String, source: File): Boolean = false

    /** The file at [path] with its size and modified time, or null when there is none. */
    fun stamp(path: String): LocalItem?

    /** Copies the file at [path] into [to]; null when it could not be read whole, as while a save lands. */
    fun snapshot(path: String, to: File): Snap?

    /** Stages an encrypted Drive copy of a locally plaintext attachment. */
    fun snapshotEncryptedAttachment(path: String, to: File, stopped: () -> Boolean): Snap? = null

    /** Restores a sealed attachment only after authentication and the planned local stamp still matches. */
    fun restoreEncryptedAttachment(path: String, from: File, planned: LocalItem?, stopped: () -> Boolean): Restored? = null

    fun readText(path: String): String?

    /** A bounded, stable read of an unsealed Markdown note; null when its ownership is unknown. */
    fun readMarkdown(path: String, maxBytes: Int): String? =
        readText(path)?.takeIf { it.toByteArray(Charsets.UTF_8).size <= maxBytes }

    /** A new file at [path] holding [from], with its folders made; false when it could not be made or the path is taken. */
    fun create(path: String, from: File): Boolean

    /** Puts [from]'s bytes in place of the file at [path]. */
    fun overwrite(path: String, from: File): Boolean

    /** Moves the file at [from] to [to]; false when [to] is taken. */
    fun move(from: String, to: String): Boolean

    /** Deletes the file at [path], never into Trash. */
    fun delete(path: String): Boolean

    /** Deletes the folder at [path] when no file is left anywhere inside it. */
    fun removeIfEmpty(path: String): Boolean

    /** Moves the note or folder at [path] to xnotes Trash, as the explorer would. */
    fun trash(path: String): Boolean

    /** Puts [file], a version of [path] that was not kept, in xnotes Trash as though it had been there. */
    fun keepInTrash(file: File, path: String): Boolean

    /** Whether a staged attachment is an encrypted vault stream. */
    fun isEncryptedAttachment(file: File): Boolean = false

    /** Keep a linked version in Trash in the form the local app can open. */
    fun keepLinkedVersionInTrash(file: File, path: String, stopped: () -> Boolean): Boolean = keepInTrash(file, path)

    /** Removes a temporary plaintext staging file. */
    fun clearTemporary(file: File) { file.delete() }

    /** A small cover of the note at [path] for the cloud to show, or null. */
    fun cover(path: String, modified: Long): ByteArray?
}

/** The records, as this device keeps them. */
interface RecordStore {
    fun all(): List<SyncRecord>
    operator fun get(path: String): SyncRecord?
    fun put(r: SyncRecord)
    fun remove(path: String)
    fun removeWithin(path: String)
    fun save()
}

/** What a pass tells the app as it goes. */
interface SyncEvents {
    /** The steps a run is about to take, against [scan]. */
    fun planned(steps: List<Step>, scan: Folder.Scan) {}

    fun progress(path: String, up: Boolean, done: Long, total: Long) {}

    /** A transfer ended; [bytes] went when it got through, else -1. */
    fun finished(path: String, up: Boolean, bytes: Long) {}

    fun logged(kind: LogKind, path: String, detail: String = "", device: String = "") {}
}
