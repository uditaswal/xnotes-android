package com.xnotes.core.sync

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** Which way a pass moves things. */
enum class Direction {
    /** Reads both sides and says what waits, moving nothing. */
    FETCH,

    /** Brings Drive's changes here. */
    PULL,

    /** Sends this device's changes to Drive. */
    PUSH,

    /** Both. */
    SYNC,
    ;

    val pulls: Boolean get() = this == PULL || this == SYNC
    val pushes: Boolean get() = this == PUSH || this == SYNC
}

/** What the user answers a question with. */
enum class Answer { MINE, THEIRS, BOTH, KEEP, DELETE }

/** What may not be touched now, asked again as each step runs. */
class Holds(val held: (String) -> Boolean = { false }, val uploadDue: (String) -> Boolean = { false })

/** How a pass plans. */
class Options(
    val fetchAll: Boolean = false,
    val joining: Boolean = false,
    /** The explorer itself deleted notes since the last pass, so an empty top folder is believed. */
    val trustEmpty: Boolean = false,
    /** Protected notes and their vault files need a separate per-device opt-in. */
    val syncLockedNotes: Boolean = false,
)

/** What a pass leaves: [status] is the plan as the pass ended, which is what still waits, with the folder and Drive as last read. */
class Outcome(val status: Plan, val scan: Folder.Scan, val remote: List<RemoteItem>, val acted: Boolean)

/**
 * Carries passes out: reads the folder and Drive, plans with [Planner], and runs the steps one note
 * at a time, so a pass cut short leaves some notes done and the rest for the next. The ignore file
 * is synced on its own before anything else is planned, and a pass stops if it cannot be.
 *
 * A push reads Drive's head first, uploads, then checks the revision just before its own is that
 * head: if not, another device's upload landed in between, and that is a question. When it is,
 * the replaced revision is deleted from Drive, and only that one (section 3.3 of the plan).
 */
class Syncer(
    private val cloud: Cloud,
    private val folder: Folder,
    private val store: RecordStore,
    private val work: File,
    private val device: String,
    private val events: SyncEvents = object : SyncEvents {},
    /** Merges a helper's two versions over their base; null when one does not read. */
    private val merge: (name: String, base: String?, mine: String, theirs: String, mineNewer: Boolean) -> String? = { _, _, _, _, _ -> null },
) {

    /** Drive's files and folders by id, as last listed and as this device's own steps changed them since. */
    private val remote = LinkedHashMap<String, RemoteItem>()
    private var listed = false

    /** Drive as this device last knew it, or null before it was read. */
    val known: List<RemoteItem>? get() = synchronized(remote) { if (listed) remote.values.toList() else null }

    /** Forgets what Drive held, as after signing out. */
    fun forget() = synchronized(remote) {
        remote.clear()
        listed = false
    }

    /** Reads Drive again when [full], when it was never read, or when it says something changed. */
    fun refresh(full: Boolean) {
        if (!full && synchronized(remote) { listed } && !cloud.changed()) return
        val items = cloud.list()
        synchronized(remote) {
            remote.clear()
            for (d in items) remote[d.id] = d
            listed = true
        }
    }

    // --- passes ---

    /**
     * What waits, with nothing moved and Drive not read: as last listed, or with the records standing
     * in for it before it was, so only this device's own changes show.
     */
    fun look(holds: Holds, options: Options): Outcome {
        val scan = scan(options)
        val stand = synchronized(remote) { if (listed) null else store.all().filter { it.id.isNotEmpty() }.map { RemoteItem(it.id, it.path, false, it.md5, it.revision, vaultProtected = it.vaultProtected) } }
        val plan = plan(scan, holds, options, null, stand ?: items())
        return Outcome(plan, scan, stand ?: items(), false)
    }

    private fun checkInterruptedMove(): Folder.Scan {
        val scan = folder.scan()
        if (scan.interruptedMoves.isNotEmpty()) throw InterruptedAttachmentMove(scan.interruptedMoves.first())
        return scan
    }

    private fun scan(options: Options): Folder.Scan {
        val scan = checkInterruptedMove()
        val protectedKeys = scan.protectedPaths.mapTo(HashSet(), SyncPaths::key)
        var protectedRecords = false
        for (record in store.all()) {
            if (!record.vaultProtected && key(record.path) in protectedKeys) {
                store.put(record.copy(vaultProtected = true))
                protectedRecords = true
            }
        }
        // Keep the protection even if a locked note later disappears while sync is off.
        if (protectedRecords) store.save()
        if (scan.empty && !options.trustEmpty && store.all().any { SyncPaths.kind(it.path, false) == SyncPaths.Kind.DOCUMENT }) throw UnreadableFolder()
        return scan
    }

    fun pass(direction: Direction, holds: Holds, options: Options, stopped: () -> Boolean = { false }): Outcome {
        var scan = scan(options)
        var acted = false
        if (direction != Direction.FETCH) {
            val first = chosen(plan(scan, holds, options, setOf(key(SyncPaths.IGNORE_PATH))).steps, direction)
            if (first.isNotEmpty()) {
                events.planned(first, scan)
                val run = Run(holds, scan, stopped, direction.pushes, options)
                run.all(first, strict = true)
                acted = true
                if (run.touched) scan = this.scan(options)
            }
        }
        if (options.syncLockedNotes && direction != Direction.FETCH) {
            // Establish wrapped keys and folder markers before any protected note can move.
            val metadata = buildSet {
                addAll(scan.items.filter { !it.folder && SyncPaths.kind(it.path, false, includeVault = true) == SyncPaths.Kind.VAULT }.map { key(it.path) })
                addAll(items().filter { !it.folder && SyncPaths.kind(it.path, false, includeVault = true) == SyncPaths.Kind.VAULT }.map { key(it.path) })
                addAll(store.all().filter { SyncPaths.kind(it.path, false, includeVault = true) == SyncPaths.Kind.VAULT }.map { key(it.path) })
            }
            if (metadata.isNotEmpty()) {
                val steps = chosen(plan(scan, holds, options, metadata).steps, direction)
                if (steps.isNotEmpty()) {
                    events.planned(steps, scan)
                    val run = Run(holds, scan, stopped, direction.pushes, options)
                    run.all(steps, strict = true, vaultPhase = true)
                    acted = true
                    if (run.touched) scan = this.scan(options)
                }
            }
        }
        val plan = plan(scan, holds, options, null)
        if (direction == Direction.FETCH) return Outcome(plan, scan, items(), acted)
        val steps = chosen(plan.steps, direction)
        if (steps.isEmpty()) return Outcome(plan, scan, items(), acted)
        events.planned(steps, scan)
        val run = Run(holds, scan, stopped, direction.pushes, options)
        run.all(steps, strict = false)
        if (run.touched) scan = this.scan(options)
        return Outcome(plan(scan, holds, options, null), scan, items(), true)
    }

    private fun plan(scan: Folder.Scan, holds: Holds, options: Options, only: Set<String>?, remote: List<RemoteItem> = items()): Plan {
        val currentIgnore = readIgnore(scan)
        val text = if (only == setOf(key(SyncPaths.IGNORE_PATH))) "" else currentIgnore
        val records = store.all()
        val protectedPaths = buildSet {
            addAll(scan.protectedPaths.map(SyncPaths::key))
            addAll(records.filter { it.vaultProtected }.map { key(it.path) })
            addAll(remote.filter { it.vaultProtected }.map { key(it.path) })
        }
        val protectedFolders = remote.filter {
            !it.folder && SyncPaths.name(it.path) == SyncPaths.VAULT_MARKER
        }.map { SyncPaths.parent(it.path) }
        val ignore = SyncIgnore(text)
        val vaultReady = vaultReady(scan, remote, records, ignore, options)
        val assetCandidates = (scan.items.map { it.path } + remote.map { it.path } + records.map { it.path })
            .any { SyncPaths.kind(it, false) == SyncPaths.Kind.ASSET }
        val assets = if (assetCandidates) attachmentIndex(scan, remote, records, ignore, holds, options) else null
        // An attachment with no local copy and no record: a download alone, which other notes need not hold up.
        val recorded = records.mapTo(HashSet()) { key(it.path) }
        fun restores(p: String) = key(p) !in scan.byKey && key(p) !in recorded && assets?.restorable(p) == true
        return Planner.plan(
            PlanInputs(
                records, scan.items, remote, SyncIgnore(text), folder::md5, holds.held, holds.uploadDue,
                { p -> scan.unread.any { SyncPaths.within(p, it) || SyncPaths.within(it, p) } }, options.joining, options.fetchAll, only,
                excluded = { p ->
                    val vaultMetadata = SyncPaths.kind(p, false, includeVault = true) == SyncPaths.Kind.VAULT
                    val protectedNote = !vaultMetadata && (key(p) in protectedPaths || protectedFolders.any { SyncPaths.within(p, it) } || assets?.requiresEncryption(p) == true)
                    (SyncPaths.kind(p, false) == SyncPaths.Kind.ASSET && assets?.eligible(p) != true && !restores(p)) ||
                        !commentReady(p, scan, remote, records, ignore, holds) || (!options.syncLockedNotes && (vaultMetadata || protectedNote)) ||
                        (options.syncLockedNotes && !vaultReady && protectedNote)
                },
                includeVault = options.syncLockedNotes,
                requiresEncrypted = { p -> SyncPaths.kind(p, false) == SyncPaths.Kind.ASSET &&
                    (assets?.requiresEncryption(p) == true || records.any { key(it.path) == key(p) && it.vaultProtected } || remote.any { key(it.path) == key(p) && it.vaultProtected }) },
            ),
        )
    }

    /** An unreadable ignore file must never be treated as permission to upload everything. */
    private fun readIgnore(scan: Folder.Scan): String {
        val text = folder.readText(SyncPaths.IGNORE_PATH)
        if (text != null) return text
        if (key(SyncPaths.IGNORE_PATH) in scan.byKey || scan.unread.any { SyncPaths.within(SyncPaths.IGNORE_PATH, it) }) throw UnreadableIgnore()
        return ""
    }

    /** Every vault file must be level before protected notes or comments move. */
    private fun vaultReady(scan: Folder.Scan, remote: List<RemoteItem>, records: List<SyncRecord>, ignore: SyncIgnore, options: Options): Boolean {
        fun metadata(path: String) = SyncPaths.kind(path, false, includeVault = true) == SyncPaths.Kind.VAULT
        val localMetadata = scan.items.filter { !it.folder && metadata(it.path) }.associateBy { key(it.path) }
        val remoteMetadata = remote.filter { !it.folder && metadata(it.path) }.groupBy { key(it.path) }
        val metadataRecords = records.filter { metadata(it.path) }.associateBy { key(it.path) }
        val metadataPaths = localMetadata.keys + remoteMetadata.keys + metadataRecords.keys
        return options.syncLockedNotes && key(SyncPaths.VAULT_KEYS) in metadataPaths && metadataPaths.all { k ->
            val local = localMetadata[k]
            val remoteFile = remoteMetadata[k].orEmpty().singleOrNull()
            val record = metadataRecords[k]
            local != null && remoteFile != null && record != null && record.question == null &&
                record.id.isNotEmpty() && record.id == remoteFile.id && remoteFile.md5.isNotEmpty() &&
                record.md5 == remoteFile.md5 && folder.md5(local.path) == remoteFile.md5 &&
                !ignore.ignored(local.path, false)
        }
    }

    /** Comments wait for their note to be closed, not ignored and identical on both sides. */
    private fun commentReady(path: String, scan: Folder.Scan, remote: List<RemoteItem>, records: List<SyncRecord>, ignore: SyncIgnore, holds: Holds): Boolean {
        val owner = SyncPaths.commentOwner(path) ?: return true
        return noteReady(owner, scan, remote, records, ignore, holds)
    }

    private fun noteReady(owner: String, scan: Folder.Scan, remote: List<RemoteItem>, records: List<SyncRecord>, ignore: SyncIgnore, holds: Holds): Boolean {
        if (ignore.ignored(owner, false) || holds.held(owner)) return false
        val local = scan.byKey[key(owner)]?.takeIf { !it.folder } ?: return false
        val there = remote.filter { !it.folder && key(it.path) == key(owner) }.singleOrNull() ?: return false
        val record = records.firstOrNull { key(it.path) == key(owner) } ?: return false
        return record.question == null && record.id == there.id && there.md5.isNotEmpty() &&
            record.md5 == there.md5 && folder.md5(local.path) == there.md5
    }

    /** Collect only attachments referenced by readable, synchronized and unignored notes. */
    private fun attachmentIndex(scan: Folder.Scan, remote: List<RemoteItem>, records: List<SyncRecord>, ignore: SyncIgnore, holds: Holds, options: Options): AttachmentIndex {
        fun markdown(path: String) = com.xnotes.core.util.DocumentKind.ofName(SyncPaths.name(path)) == com.xnotes.core.util.DocumentKind.MARKDOWN &&
            SyncPaths.kind(path, false) == SyncPaths.Kind.DOCUMENT
        val notes = ArrayList<AttachmentNote>()
        val localNotes = scan.items.filter { !it.folder && markdown(it.path) }
        val localKeys = localNotes.mapTo(HashSet()) { key(it.path) }
        val protectedKeys = scan.protectedPaths.mapTo(HashSet(), SyncPaths::key)
        val protectedFolders = remote.filter { !it.folder && SyncPaths.name(it.path) == SyncPaths.VAULT_MARKER }.map { SyncPaths.parent(it.path) }
        val vaultUsable = vaultReady(scan, remote, records, ignore, options)
        for (note in localNotes) {
            val before = folder.stamp(note.path)
            val locked = key(note.path) in protectedKeys || remote.any { key(it.path) == key(note.path) && it.vaultProtected } || protectedFolders.any { SyncPaths.within(note.path, it) }
            val text = if (holds.held(note.path) || locked && !vaultUsable) null else folder.readMarkdown(note.path, 8 * 1024 * 1024)
            val refs = text?.let { runCatching { MarkdownAssets.references(note.path, it) }.getOrNull() }
            val ready = noteReady(note.path, scan, remote, records, ignore, holds)
            val stable = before != null && folder.stamp(note.path) == before
            notes += AttachmentNote(note.path, if (stable) refs else null, stable && ready, locked = locked)
        }
        // A remote-only, unreadable, or sealed note could name any file in its attachment folder.
        for (d in remote) if (!d.folder && markdown(d.path) && key(d.path) !in localKeys) notes += AttachmentNote(d.path, null, false)
        for (p in scan.unread) if (markdown(p) && key(p) !in localKeys) notes += AttachmentNote(p, null, false)
        val unreadFolders = scan.unread.filterNot(::markdown).toMutableSet()
        if (!vaultUsable) unreadFolders += protectedFolders
        return AttachmentIndex(notes, unreadFolders)
    }

    /** The steps [direction] takes; a move or fetch it leaves out keeps out what was planned on top of it. */
    private fun chosen(steps: List<Step>, direction: Direction): List<Step> {
        val dropped = HashSet<String>()
        val unfetched = HashSet<String>()
        val out = ArrayList<Step>()
        for (s in steps) {
            val ok = when (s) {
                is Step.Upload, is Step.DeleteThere, is Step.MoveThere, is Step.RemoveFolderThere, is Step.DropRevision -> direction.pushes
                is Step.Download, is Step.TrashHere, is Step.DeleteHere, is Step.MoveHere, is Step.RemoveFolderHere, is Step.Merge -> direction.pulls
                else -> true
            }
            if (ok) {
                out += s
            } else if (s is Step.MoveThere || s is Step.MoveHere) {
                dropped += key(s.path)
                fromOf(s)?.let { dropped += key(it) }
            } else if (s is Step.Download) {
                unfetched += s.remote.id
            }
        }
        // A file fetched before it leaves Drive never leaves unfetched.
        if (unfetched.isNotEmpty()) out.removeAll { it is Step.DeleteThere && it.remote.id in unfetched }
        if (dropped.isEmpty()) return out
        return out.filter { s -> key(s.path) !in dropped && fromOf(s)?.let { key(it) in dropped } != true }
    }

    // --- what the user asks for ---

    /** Answers the question on [path]; the answer is the go-ahead, so nothing waits on the note being open. */
    fun answer(path: String, a: Answer, options: Options = Options(), holds: Holds = Holds(), stopped: () -> Boolean = { false }): Boolean {
        checkInterruptedMove()
        val r = store[path] ?: return false
        val q = r.question ?: return false
        val kind = SyncPaths.kind(path, false, includeVault = true)
        if (kind == SyncPaths.Kind.VAULT || stopped()) return false
        if (kind == SyncPaths.Kind.COMMENT || kind == SyncPaths.Kind.ASSET) {
            val allowed = when (q) {
                Question.CONFLICT -> a == Answer.MINE || a == Answer.THEIRS
                Question.DELETED_THERE, Question.EDITED_THERE -> a == Answer.KEEP || a == Answer.DELETE
            }
            if (!allowed) return false
            val scan = scan(options)
            val remote = items()
            val records = store.all()
            val ignore = SyncIgnore(readIgnore(scan))
            val owners = if (kind == SyncPaths.Kind.COMMENT) {
                if (!commentReady(path, scan, remote, records, ignore, holds)) return false
                setOf(SyncPaths.commentOwner(path) ?: return false)
            } else attachmentIndex(scan, remote, records, ignore, holds, options).owners(path)
            if (owners.isEmpty()) return false
            for (owner in owners) {
                if (stopped()) throw Stopped()
                val ownerRecord = store[owner] ?: return false
                val ownerHead = cloud.get(ownerRecord.id, owner) ?: return false
                if (ownerHead.md5.isEmpty() || ownerHead.md5 != ownerRecord.md5) return false
            }
            val protectedFile = r.vaultProtected || scan.protectedPaths.any { key(it) == key(path) } ||
                remote.any { key(it.path) == key(path) && it.vaultProtected } ||
                remote.any { !it.folder && SyncPaths.name(it.path) == SyncPaths.VAULT_MARKER && SyncPaths.within(path, SyncPaths.parent(it.path)) } ||
                kind == SyncPaths.Kind.ASSET && attachmentIndex(scan, remote, records, ignore, holds, options).requiresEncryption(path)
            if (protectedFile && !vaultReady(scan, remote, records, ignore, options)) return false
            val run = Run(holds, scan, stopped, pushes = true, options = options)
            val ok = if (q == Question.CONFLICT) run.linkedConflict(r, a) else run.linkedDeletion(r, a)
            if (ok) events.logged(LogKind.ANSWERED, path, a.name)
            store.save()
            return ok
        }
        val run = Run(Holds(), Folder.Scan(emptyList()), stopped, pushes = true, options = options)
        val ok = when (q) {
            Question.CONFLICT -> run.conflict(r, a)
            Question.DELETED_THERE -> when (a) {
                Answer.KEEP -> {
                    store.remove(path)
                    run.upload(path, null) != null
                }
                Answer.DELETE -> folder.trash(path).also { if (it) store.remove(path) }
                else -> false
            }
            Question.EDITED_THERE -> when (a) {
                Answer.KEEP -> {
                    val d = cloud.get(r.id, path)
                    store.remove(path)
                    d == null || run.download(path, d, null)
                }
                Answer.DELETE -> {
                    if (stopped()) throw Stopped()
                    cloud.delete(r.id)
                    forgetRemote(r.id)
                    store.remove(path)
                    true
                }
                else -> false
            }
        }
        if (ok) events.logged(LogKind.ANSWERED, path, a.name)
        store.save()
        return ok
    }

    /** Downloads the note only Drive holds at [path], for opening it. */
    fun fetch(path: String, options: Options = Options(), stopped: () -> Boolean = { false }): Boolean {
        checkInterruptedMove()
        if (SyncPaths.kind(path, false) == SyncPaths.Kind.ASSET) return false
        val allRemote = items()
        val d = allRemote.filter { !it.folder && key(it.path) == key(path) }.minWithOrNull(compareBy({ it.created }, { it.id })) ?: return false
        val protectedFile = d.vaultProtected || store[path]?.vaultProtected == true || allRemote.any {
            !it.folder && SyncPaths.name(it.path) == SyncPaths.VAULT_MARKER && SyncPaths.within(path, SyncPaths.parent(it.path))
        }
        if (protectedFile) {
            // A manual open must obey the same consent and metadata checks as a normal pass.
            val allowed = plan(scan(options), Holds(), options, null, allRemote)
            if (allowed.cloudOnly.none { it.id == d.id } && allowed.steps.none { it is Step.Download && it.remote.id == d.id }) return false
        }
        val ok = Run(Holds(), Folder.Scan(emptyList()), stopped, pushes = false, options = options).download(path, d, null)
        store.save()
        return ok
    }

    /** The other device's version of the note at [path], for Compare. */
    fun theirs(path: String, to: File, stopped: () -> Boolean = { false }): Boolean {
        if (stopped()) throw Stopped()
        val r = store[path] ?: return false
        val head = cloud.get(r.id, path) ?: return false
        FileOutputStream(to).use { cloud.download(r.id, theirsAt(r, head), it) {} }
        if (stopped()) {
            to.delete()
            throw Stopped()
        }
        return true
    }

    /** Deletes the note only Drive holds at [path] on every device, keeping a copy in this device's Trash, as it is nowhere else. */
    fun deleteCloudOnly(path: String, stopped: () -> Boolean = { false }): Boolean {
        checkInterruptedMove()
        val d = items().firstOrNull { !it.folder && key(it.path) == key(path) } ?: return false
        val temp = temp("gone")
        try {
            if (stopped()) throw Stopped()
            FileOutputStream(temp).use { cloud.download(d.id, null, it) {} }
            if (stopped()) throw Stopped()
            if (!folder.keepInTrash(temp, path)) return false
            if (stopped()) throw Stopped()
            cloud.delete(d.id)
            forgetRemote(d.id)
            events.logged(LogKind.DELETED_THERE, path)
            return true
        } finally {
            temp.delete()
        }
    }

    /**
     * Don't sync ([on]), or Sync again, for the note or folder at [path], or with an empty one the
     * top folder: only its own line is added, last, or taken out. Whether a note syncs is every
     * line together, so lines for folders above it and patterns of the user's own stay as they are.
     */
    fun ignore(path: String, isFolder: Boolean, on: Boolean): Boolean {
        val text = readIgnore(checkInterruptedMove())
        val line = if (path.isEmpty()) SyncIgnore.EVERYTHING else SyncIgnore.lineFor(path, isFolder)
        val without = SyncIgnore.removing(text, line)
        val next = if (on) SyncIgnore.adding(without, line) else without
        if (next == text) return true
        val temp = temp("ignore")
        try {
            temp.writeText(next)
            val ok = if (folder.stamp(SyncPaths.IGNORE_PATH) != null) folder.overwrite(SyncPaths.IGNORE_PATH, temp) else folder.create(SyncPaths.IGNORE_PATH, temp)
            if (ok) events.logged(if (on) LogKind.IGNORED else LogKind.SYNCED_AGAIN, path)
            return ok
        } finally {
            temp.delete()
        }
    }

    // --- one run of steps ---

    private inner class Run(val holds: Holds, val scan: Folder.Scan, val stopped: () -> Boolean, val pushes: Boolean, val options: Options) {
        /** Whether a step changed the local folder, so it is read again. */
        var touched = false

        /** The local files as planned, with this run's moves applied. */
        private val here = HashMap(scan.byKey)

        private fun moved(from: String, to: String) {
            here.remove(key(from))?.let { here[key(to)] = it.copy(path = to) }
        }

        fun all(steps: List<Step>, strict: Boolean, vaultPhase: Boolean = false) {
            val failed = HashSet<String>()
            var saved = System.nanoTime()
            try {
                for (s in steps) {
                    if (stopped()) throw Stopped()
                    val from = fromOf(s)
                    if (key(s.path) in failed || from != null && key(from) in failed) continue
                    val ok = try {
                        step(s)
                    } catch (e: CloudException) {
                        if (e.stopsPass) throw e
                        false
                    } catch (e: IOException) {
                        if (stopped()) throw Stopped()
                        throw e
                    }
                    if (s is Step.MoveHere || s is Step.Rename || s is Step.RenameThere && s.follow) {
                        // A provider may leave a recovery barrier even when its move reports failure.
                        checkInterruptedMove()
                    }
                    if (!ok) {
                        // The ignore file must be level before any note is planned against it.
                        if (strict) {
                            if (vaultPhase) throw VaultMetadataBlocked()
                            throw IOException("the ignore file did not sync")
                        }
                        failed += key(s.path)
                        from?.let { failed += key(it) }
                    }
                    if (System.nanoTime() - saved > SAVE_EVERY_NS) {
                        store.save()
                        saved = System.nanoTime()
                    }
                }
            } finally {
                store.save()
            }
        }

        /** Recheck attachment ownership because a note may have changed since planning. */
        private fun attachmentPolicy(path: String): AttachmentIndex? {
            if (SyncPaths.kind(path, false) != SyncPaths.Kind.ASSET) return null
            val current = checkInterruptedMove()
            val ignore = SyncIgnore(readIgnore(current))
            return attachmentIndex(current, items(), store.all(), ignore, holds, options)
        }

        /** [restore]: the caller only downloads a file this device does not have. */
        private fun attachmentAllowed(path: String, restore: Boolean = false): Boolean {
            if (SyncPaths.kind(path, false) != SyncPaths.Kind.ASSET) return true
            val index = attachmentPolicy(path) ?: return false
            return index.eligible(path) ||
                restore && store[path] == null && folder.stamp(path) == null && index.restorable(path)
        }

        /** One step; false when it did not go through and its note waits for the next pass. */
        private fun step(s: Step): Boolean {
            if (!attachmentAllowed(s.path, restore = s is Step.Download && here[key(s.path)] == null)) return false
            return when (s) {
            is Step.Link -> link(s)
            is Step.Settle -> {
                store.put((store[s.path] ?: s.record).copy(path = s.path, size = s.size, modified = s.modified))
                true
            }
            is Step.Forget -> {
                store.remove(s.path)
                true
            }
            is Step.Upload -> upload(s.path, s.over) != null
            is Step.Download -> download(s.path, s.remote, here[key(s.path)])
            is Step.Merge -> merge(s)
            is Step.DeleteThere -> deleteThere(s.path, s.remote)
            is Step.TrashHere -> trashHere(s)
            is Step.DeleteHere -> deleteHere(s.path)
            is Step.MoveThere -> moveThere(s)
            is Step.MoveHere -> moveHere(s.path, s.from, s.remote)
            is Step.Rename -> rename(s)
            is Step.RenameThere -> renameThere(s)
            is Step.Ask -> ask(s)
            is Step.RemoveFolderThere -> {
                if (cloud.removeFolder(s.path, s.remote.id)) forgetRemote(s.remote.id)
                true
            }
            is Step.RemoveFolderHere -> {
                if (folder.removeIfEmpty(s.path)) touched = true
                true
            }
            is Step.DropRevision -> dropRevisions(s.path, s.record)
            }
        }

        private fun link(s: Step.Link): Boolean {
            val old = store[s.path]
            store.put(
                SyncRecord(
                    s.path, s.remote.id, revision = s.remote.revision, md5 = s.remote.md5, size = s.local?.size ?: -1L, modified = s.local?.modified ?: -1L,
                    drops = old?.takeIf { it.id == s.remote.id }?.drops.orEmpty(), base = if (helper(s.path)) folder.readText(s.path) else null,
                    vaultProtected = s.remote.vaultProtected || folder.vaultProtected(s.path) == true || old?.vaultProtected == true,
                    localMd5 = old?.takeIf { it.id == s.remote.id && it.md5 == s.remote.md5 }?.localMd5.orEmpty(),
                ),
            )
            return true
        }

        /** Pushes the file at [path]; [check] stops when Drive's file moved on since it was planned. The record it leaves, or null. */
        fun upload(path: String, over: RemoteItem?, check: Boolean = true): SyncRecord? {
            val temp = temp("up")
            var sent = -1L
            try {
                if (stopped()) throw Stopped()
                val kind = SyncPaths.kind(path, false)
                val isAsset = kind == SyncPaths.Kind.ASSET
                val policySensitive = kind in setOf(SyncPaths.Kind.DOCUMENT, SyncPaths.Kind.COMMENT, SyncPaths.Kind.ASSET)
                val protectionEpoch = folder.protectionEpoch()
                if (!attachmentAllowed(path)) return null
                val old = store[path]
                // A previously encrypted Drive attachment must never be silently downgraded.
                val retainProtection = isAsset && (old?.vaultProtected == true || over?.vaultProtected == true)
                val encryptedAttachment = retainProtection || attachmentPolicy(path)?.requiresEncryption(path) == true
                val snap = if (encryptedAttachment) folder.snapshotEncryptedAttachment(path, temp, stopped) else folder.snapshot(path, temp)
                snap ?: return null
                var before: RemoteItem? = null
                if (over != null) {
                    before = cloud.get(over.id, path)
                    if (before == null) {
                        forgetRemote(over.id)
                        return null
                    }
                    putRemote(before)
                    if (check && before.revision != over.revision && before.md5 != over.md5) return null
                    if (SyncPaths.kind(path, false, includeVault = true) == SyncPaths.Kind.VAULT) {
                        val theirs = temp("vault-check")
                        try {
                            FileOutputStream(theirs).use { out -> cloud.download(before.id, null, out) {} }
                            if (before.md5.isNotEmpty() && md5(theirs) != before.md5) return null
                            if (!folder.vaultMetadataCompatible(path, theirs)) return null
                        } finally {
                            theirs.delete()
                        }
                    }
                    // Drive holds these bytes already: an open note's stamp moved with nothing new in it.
                    if (before.md5.isNotEmpty() && before.md5 == snap.md5) {
                        val r = SyncRecord(
                            path, before.id, revision = before.revision, md5 = before.md5, size = snap.size, modified = snap.modified,
                            drops = old?.takeIf { it.id == before.id }?.drops.orEmpty(), base = base(path, temp),
                            vaultProtected = snap.vaultProtected, localMd5 = snap.localMd5,
                        )
                        store.put(r)
                        return r
                    }
                }
                if (stopped()) throw Stopped()
                if (!attachmentAllowed(path) || (retainProtection || attachmentPolicy(path)?.requiresEncryption(path) == true) != encryptedAttachment ||
                    policySensitive && folder.protectionEpoch() != protectionEpoch) return null
                val total = temp.length()
                events.progress(path, true, 0L, total)
                val cover = runCatching { folder.cover(path, snap.modified) }.getOrNull()
                val d = cloud.upload(path, over?.id, temp, cover, device, { events.progress(path, true, it, total) }) {
                    stopped() || policySensitive && folder.protectionEpoch() != protectionEpoch
                }
                putRemote(d)
                val drops = ArrayList(old?.takeIf { it.id == d.id }?.drops.orEmpty())
                var question: Question? = null
                var theirs = ""
                if (before != null) {
                    val revisions = runCatching { cloud.revisions(d.id) }.getOrNull()
                    val at = revisions?.indexOfFirst { it.id == d.revision } ?: -1
                    val replaced = if (revisions != null && at > 0) revisions[at - 1] else null
                    when {
                        replaced == null -> Unit
                        replaced.id == before.revision || replaced.md5 == snap.md5 -> drops += replaced.id
                        // Another device's upload landed between the look and ours: kept, and asked about.
                        else -> {
                            question = Question.CONFLICT
                            theirs = replaced.id
                        }
                    }
                }
                val r = SyncRecord(
                    path, d.id, revision = d.revision, md5 = d.md5.ifEmpty { snap.md5 }, size = snap.size, modified = snap.modified,
                    drops = drops, question = question, theirRevision = theirs, base = base(path, temp),
                    vaultProtected = snap.vaultProtected, localMd5 = snap.localMd5,
                )
                store.put(r)
                sent = total
                events.logged(LogKind.UPLOADED, path, snap.size.toString())
                if (question != null) events.logged(LogKind.ASKED, path, question.name)
                if (drops.isNotEmpty()) dropRevisions(path, r)
                return store[path]
            } finally {
                temp.delete()
                events.finished(path, true, sent)
            }
        }

        /** Pulls Drive's file into [path]; [planned] is the local file as planned, which must not have changed since. */
        fun download(path: String, d: RemoteItem, planned: LocalItem?): Boolean {
            if (holds.held(path)) return false
            val temp = temp("down")
            var got = -1L
            try {
                events.progress(path, false, 0L, d.size)
                FileOutputStream(temp).use { out -> cloud.download(d.id, null, out) { events.progress(path, false, it, d.size) } }
                if (stopped()) throw Stopped()
                if (!attachmentAllowed(path, restore = planned == null)) return false
                val md5 = md5(temp)
                // Drive's file changed since it was listed: it comes down next pass.
                if (d.md5.isNotEmpty() && md5 != d.md5) return false
                val asset = SyncPaths.kind(path, false) == SyncPaths.Kind.ASSET
                val sealedAsset = asset && folder.isEncryptedAttachment(temp)
                // Drive properties can be missing or stale. Never write an encrypted blob
                // as a normal attachment, or accept plaintext advertised as encrypted.
                if (asset && d.vaultProtected && !sealedAsset) return false
                if (sealedAsset && !options.syncLockedNotes) return false
                val restored = if (sealedAsset) {
                    val current = checkInterruptedMove()
                    if (!vaultReady(current, items(), store.all(), SyncIgnore(readIgnore(current)), options)) return false
                    if (holds.held(path)) return false
                    folder.restoreEncryptedAttachment(path, temp, planned, stopped) ?: return false
                } else {
                    val now = folder.stamp(path)
                    if (now != null) {
                        if (planned == null || now.size != planned.size || now.modified != planned.modified) return false
                        if (holds.held(path) || !folder.overwrite(path, temp)) return false
                    } else if (planned != null || !folder.create(path, temp)) {
                        return false
                    }
                    null
                }
                touched = true
                val stamp = folder.stamp(path)
                store.put(
                    SyncRecord(
                        path, d.id, revision = d.revision, md5 = d.md5.ifEmpty { md5 }, size = stamp?.size ?: -1L, modified = stamp?.modified ?: -1L,
                        base = base(path, temp), vaultProtected = sealedAsset || d.vaultProtected || folder.vaultProtected(path) == true,
                        localMd5 = restored?.localMd5.orEmpty(),
                    ),
                )
                got = temp.length()
                events.logged(LogKind.DOWNLOADED, path, device = d.device)
                return true
            } finally {
                temp.delete()
                events.finished(path, false, got)
            }
        }

        /** A helper changed on both sides: merged here over Drive's copy, which the record then holds, and the merge sent when this run pushes. */
        private fun merge(s: Step.Merge): Boolean {
            val mine = folder.readText(s.path) ?: return false
            val out = ByteArrayOutputStream()
            cloud.download(s.remote.id, null, out) {}
            val theirs = out.toString(Charsets.UTF_8.name())
            val merged = merge(SyncPaths.name(s.path), s.base, mine, theirs, s.mineNewer) ?: return false
            val temp = temp("merge")
            try {
                temp.writeText(merged)
                if (merged != mine) {
                    if (!folder.overwrite(s.path, temp)) return false
                    touched = true
                }
                val stamp = folder.stamp(s.path)
                // With the merge holding more than Drive's copy, the record's stamp never matches, so the next push sends it.
                val level = merged == theirs
                store.put(
                    SyncRecord(
                        s.path, s.remote.id, revision = s.remote.revision, md5 = s.remote.md5, size = if (level) stamp?.size ?: -1L else -1L,
                        modified = if (level) stamp?.modified ?: -1L else -1L, base = theirs,
                    ),
                )
                if (!level && pushes) upload(s.path, s.remote)
                if (merged != mine || !level) events.logged(LogKind.MERGED, s.path)
                return true
            } finally {
                temp.delete()
            }
        }

        private fun deleteThere(path: String, d: RemoteItem): Boolean {
            // Never propagate deletion of wrapped keys or recovery data automatically.
            if (path == SyncPaths.VAULT_KEYS || path == SyncPaths.VAULT_RECOVERY) return false
            cloud.delete(d.id)
            forgetRemote(d.id)
            store[path]?.takeIf { it.id == d.id || it.id.isEmpty() }?.let { store.remove(path) }
            events.logged(LogKind.DELETED_THERE, path)
            return true
        }

        private fun trashHere(s: Step.TrashHere): Boolean {
            val files = if (s.folder) scan.items.filter { !it.folder && SyncPaths.within(it.path, s.path) } else listOfNotNull(scan.byKey[key(s.path)])
            for (f in files) {
                if (holds.held(f.path)) return false
                // Changed since it was planned: looked at again next pass.
                val now = folder.stamp(f.path)
                if (now != null && (now.size != f.size || now.modified != f.modified)) return false
            }
            if (!folder.trash(s.path)) return false
            touched = true
            if (s.folder) store.removeWithin(s.path) else store.remove(s.path)
            events.logged(LogKind.TRASHED_HERE, s.path)
            return true
        }

        private fun deleteHere(path: String): Boolean {
            if (!folder.delete(path)) return false
            touched = true
            store.remove(path)
            events.logged(LogKind.DELETED_HERE, path)
            return true
        }

        private fun moveThere(s: Step.MoveThere): Boolean {
            cloud.move(s.remote.id, s.from, s.path)
            putRemote(s.remote.copy(path = s.path))
            store[s.from]?.let { r ->
                store.remove(s.from)
                store.put(r.copy(path = s.path))
            }
            events.logged(LogKind.MOVED_THERE, s.path, s.from)
            return true
        }

        /** The local file at [from] follows Drive's [d] to [path], its record with it. */
        private fun moveHere(path: String, from: String, d: RemoteItem): Boolean {
            if (holds.held(from)) return false
            val now = folder.stamp(from) ?: return false
            if (!folder.move(from, path)) return false
            touched = true
            moved(from, path)
            val r = store[from]
            if (r != null) {
                store.remove(from)
                val after = folder.stamp(path)
                // Unchanged since the record, the file takes its new stamp; an edited one keeps the old, so the edit still goes up.
                val level = now.size == r.size && now.modified == r.modified
                store.put(
                    r.copy(
                        path = path, id = d.id, size = if (level) after?.size ?: -1L else r.size,
                        modified = if (level) after?.modified ?: -1L else r.modified,
                    ),
                )
            }
            events.logged(LogKind.MOVED_HERE, path, from)
            return true
        }

        private fun rename(s: Step.Rename): Boolean {
            if (holds.held(s.from) || !folder.move(s.from, s.path)) return false
            touched = true
            moved(s.from, s.path)
            events.logged(LogKind.MOVED_HERE, s.path, s.from)
            return true
        }

        private fun renameThere(s: Step.RenameThere): Boolean {
            if (s.follow && holds.held(s.from)) return false
            cloud.move(s.remote.id, s.from, s.path)
            putRemote(s.remote.copy(path = s.path))
            events.logged(LogKind.MOVED_THERE, s.path, s.from)
            return !s.follow || moveHere(s.path, s.from, s.remote)
        }

        private fun ask(s: Step.Ask): Boolean {
            val r = s.record ?: SyncRecord(s.path, s.remote?.id.orEmpty(), vaultProtected = s.remote?.vaultProtected == true || folder.vaultProtected(s.path) == true)
            val protectedAsset = SyncPaths.kind(s.path, false) == SyncPaths.Kind.ASSET &&
                (s.remote?.vaultProtected == true || attachmentPolicy(s.path)?.requiresEncryption(s.path) == true)
            store.put(r.copy(path = s.path, question = s.question, theirRevision = s.remote?.revision.orEmpty(),
                theirDevice = s.remote?.device.orEmpty(), vaultProtected = r.vaultProtected || protectedAsset))
            events.logged(LogKind.ASKED, s.path, s.question.name, s.remote?.device.orEmpty())
            return true
        }

        /** Deletes the revisions [r] lists from Drive; one Drive refuses is let go, so none is tried for ever. */
        fun dropRevisions(path: String, r: SyncRecord): Boolean {
            if (!attachmentAllowed(path)) return false
            for (rev in r.drops) {
                if (stopped()) throw Stopped()
                try {
                    cloud.deleteRevision(r.id, rev)
                } catch (e: CloudException) {
                    if (e.stopsPass) throw e
                }
            }
            store[path]?.takeIf { it.id == r.id }?.let { now -> store.put(now.copy(drops = now.drops - r.drops.toSet())) }
            return true
        }

        /** Resolve a linked-file deletion without discarding the only remaining version. */
        fun linkedDeletion(r: SyncRecord, answer: Answer): Boolean {
            if (stopped()) throw Stopped()
            val path = r.path
            if (!attachmentAllowed(path)) return false
            return when (r.question) {
                Question.DELETED_THERE -> {
                    if (cloud.get(r.id, path) != null || folder.stamp(path) == null) return false
                    if (stopped()) throw Stopped()
                    when (answer) {
                        Answer.KEEP -> upload(path, null) != null
                        Answer.DELETE -> folder.trash(path).also { if (it) store.remove(path) }
                        else -> false
                    }
                }
                Question.EDITED_THERE -> {
                    if (folder.stamp(path) != null) return false
                    val head = cloud.get(r.id, path) ?: return false
                    if (r.theirRevision.isNotEmpty() && head.revision != r.theirRevision) return false
                    if (answer == Answer.KEEP) return download(path, head, null)
                    if (answer != Answer.DELETE) return false
                    val theirs = temp("comment-deleted")
                    try {
                        FileOutputStream(theirs).use { cloud.download(r.id, null, it) {} }
                        if (stopped()) throw Stopped()
                        if (head.md5.isNotEmpty() && md5(theirs) != head.md5) return false
                        if (!folder.linkedFileCompatible(path, theirs) || !folder.keepLinkedVersionInTrash(theirs, path, stopped)) return false
                        if (stopped()) throw Stopped()
                        if (!attachmentAllowed(path) || folder.stamp(path) != null || cloud.get(r.id, path)?.revision != head.revision) return false
                        if (stopped()) throw Stopped()
                        cloud.delete(r.id)
                        forgetRemote(r.id)
                        store.remove(path)
                        events.logged(LogKind.DELETED_THERE, path)
                        true
                    } finally {
                        theirs.delete()
                    }
                }
                else -> false
            }
        }

        /** Resolve a linked-file conflict after retaining the other version. */
        fun linkedConflict(r: SyncRecord, answer: Answer): Boolean {
            if (stopped()) throw Stopped()
            val path = r.path
            if (!attachmentAllowed(path)) return false
            val head = cloud.get(r.id, path) ?: return false
            // A later Drive change needs a fresh question, not an answer to stale bytes.
            if (r.theirRevision.isNotEmpty() && head.revision != r.theirRevision && head.revision != r.revision) return false
            val theirRevision = theirsAt(r, head)
            val theirs = temp("comment-theirs")
            val mine = temp("comment-mine")
            try {
                FileOutputStream(theirs).use { cloud.download(r.id, theirRevision, it) {} }
                if (stopped()) throw Stopped()
                val expected = if (theirRevision == null) head.md5 else cloud.revisions(r.id).firstOrNull { it.id == theirRevision }?.md5.orEmpty()
                if (expected.isNotEmpty() && md5(theirs) != expected) return false
                if (!folder.linkedFileCompatible(path, theirs)) return false
                val asset = SyncPaths.kind(path, false) == SyncPaths.Kind.ASSET
                val encrypted = asset && folder.isEncryptedAttachment(theirs)
                if (asset && theirRevision == null && head.vaultProtected && !encrypted) return false
                val before = folder.stamp(path) ?: return false
                val snap = folder.snapshot(path, mine) ?: return false
                if (folder.stamp(path) != before) return false
                if (answer == Answer.MINE) {
                    if (!folder.keepLinkedVersionInTrash(theirs, path, stopped)) return false
                    if (stopped() || folder.stamp(path) != before) return false
                    return upload(path, head) != null
                }
                if (answer != Answer.THEIRS || !folder.keepInTrash(mine, path)) return false
                if (stopped() || folder.stamp(path) != before || !attachmentAllowed(path)) return false
                val fresh = cloud.get(r.id, path) ?: return false
                if (fresh.revision != head.revision || stopped() || !attachmentAllowed(path)) return false
                val restored = if (encrypted) {
                    folder.restoreEncryptedAttachment(path, theirs, before, stopped) ?: return false
                } else {
                    if (!folder.overwrite(path, theirs)) return false
                    null
                }
                val stamp = folder.stamp(path)
                val needsEncryptedUpload = asset && !encrypted &&
                    (r.vaultProtected || head.vaultProtected || attachmentPolicy(path)?.requiresEncryption(path) == true)
                if (theirRevision != null || needsEncryptedUpload) return upload(path, head) != null
                store.put(SyncRecord(path, head.id, revision = head.revision, md5 = head.md5,
                    size = stamp?.size ?: -1L, modified = stamp?.modified ?: -1L,
                    vaultProtected = r.vaultProtected || head.vaultProtected || snap.vaultProtected,
                    localMd5 = restored?.localMd5.orEmpty()))
                return true
            } finally {
                theirs.delete()
                if (SyncPaths.kind(path, false) == SyncPaths.Kind.ASSET) folder.clearTemporary(mine) else mine.delete()
            }
        }

        /** Keep mine, Keep theirs or Keep both, for a note changed on two devices (section 3.4 of the plan). */
        fun conflict(r: SyncRecord, a: Answer): Boolean {
            val path = r.path
            if (stopped()) throw Stopped()
            val head = cloud.get(r.id, path)
            val theirRevision = head?.let { theirsAt(r, it) }
            val theirs = temp("theirs")
            try {
                if (head != null) FileOutputStream(theirs).use { cloud.download(r.id, theirRevision, it) {} }
                if (stopped()) throw Stopped()
                val cleared = r.copy(question = null, theirRevision = "", theirDevice = "")
                /** Ours stays at the path and on Drive. */
                fun keepMine(): Boolean {
                    if (head == null) {
                        store.remove(path)
                        return upload(path, null) != null
                    }
                    if (theirRevision == null) {
                        store.put(cleared)
                        return upload(path, head, check = false) != null
                    }
                    store.put(cleared.copy(revision = head.revision, md5 = head.md5, drops = cleared.drops + theirRevision))
                    return dropRevisions(path, store[path]!!)
                }
                when (a) {
                    Answer.MINE -> {
                        if (head != null && !folder.keepInTrash(theirs, path)) return false
                        return keepMine()
                    }
                    Answer.THEIRS -> {
                        if (head == null || !folder.trash(path)) return false
                        store.remove(path)
                        if (!folder.create(path, theirs)) return false
                        val stamp = folder.stamp(path)
                        if (theirRevision == null) {
                            store.put(SyncRecord(path, head.id, revision = head.revision, md5 = head.md5, size = stamp?.size ?: -1L, modified = stamp?.modified ?: -1L, base = base(path, theirs), vaultProtected = r.vaultProtected || head.vaultProtected))
                            return true
                        }
                        // Drive's head is this device's own upload: theirs goes back up over it, and both old revisions go.
                        store.put(SyncRecord(path, head.id, revision = head.revision, md5 = head.md5, drops = listOf(theirRevision), vaultProtected = r.vaultProtected || head.vaultProtected))
                        return upload(path, head, check = false) != null
                    }
                    Answer.BOTH -> {
                        if (head != null) {
                            val copy = freeName(SyncPaths.join(SyncPaths.parent(path), SyncPaths.fromDevice(SyncPaths.name(path), r.theirDevice.ifEmpty { head.device }, emptySet())))
                            if (!folder.create(copy, theirs)) return false
                            upload(copy, null)
                        }
                        return keepMine()
                    }
                    else -> return false
                }
            } finally {
                theirs.delete()
            }
        }
    }

    // --- helpers ---

    /** Theirs is Drive's head, unless the head is this device's own upload that landed on top of it: then the revision it replaced. */
    private fun theirsAt(r: SyncRecord, head: RemoteItem): String? =
        r.theirRevision.takeIf { it.isNotEmpty() && it != head.revision && head.revision == r.revision }

    private fun items(): List<RemoteItem> = synchronized(remote) { remote.values.toList() }

    private fun putRemote(d: RemoteItem) = synchronized(remote) { remote[d.id] = d }

    private fun forgetRemote(id: String) = synchronized(remote) { remote.remove(id) }

    private fun helper(path: String) = SyncPaths.kind(path, false) == SyncPaths.Kind.HELPER

    /** A helper's text, kept on its record for the next entry merge. */
    private fun base(path: String, file: File): String? = if (helper(path)) runCatching { file.readText() }.getOrNull() else null

    /** [path], or the first numbered name after it that nothing here holds. */
    private fun freeName(path: String): String {
        val parent = SyncPaths.parent(path)
        val taken = HashSet<String>()
        var at = path
        while (folder.stamp(at) != null) {
            taken += SyncPaths.name(at).lowercase()
            at = SyncPaths.join(parent, SyncPaths.numbered(SyncPaths.name(path), taken))
        }
        return at
    }

    private fun temp(prefix: String): File = File.createTempFile("$prefix-", ".bin", work.apply { mkdirs() })

    companion object {
        private const val SAVE_EVERY_NS = 2_000_000_000L

        private fun key(path: String) = SyncPaths.key(path)

        /** Where a step's file was before it, for a step that moves one. */
        fun fromOf(s: Step): String? = when (s) {
            is Step.MoveThere -> s.from
            is Step.MoveHere -> s.from
            is Step.Rename -> s.from
            is Step.RenameThere -> s.from
            else -> null
        }

        fun md5(file: File): String = FileInputStream(file).use { input ->
            val md = MessageDigest.getInstance("MD5")
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
