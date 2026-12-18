package com.xnotes.core.crypt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class VaultTest {
    private val words = Bip39(File("src/main/res/raw/bip39_english.txt").readLines())
    private val fast = 1_000

    @Test
    fun aPhraseSurvivesTheRoundTrip() {
        val entropy = VaultCrypto.randomBytes(32)
        val phrase = words.encode(entropy)
        assertEquals(24, phrase.size)
        assertArrayEquals(entropy, words.decode(phrase.joinToString(" ")))
    }

    @Test
    fun theKnownVector() {
        // 32 zero bytes spell 23 × "abandon" then "art" (the reference vector for BIP-39).
        val phrase = words.encode(ByteArray(32))
        assertEquals("art", phrase.last())
        assertTrue(phrase.dropLast(1).all { it == "abandon" })
    }

    @Test
    fun aMistypedPhraseIsCaught() {
        val phrase = words.encode(VaultCrypto.randomBytes(32)).toMutableList()
        phrase[3] = if (phrase[3] == "zoo") "abandon" else "zoo"
        assertNull(words.decode(phrase.joinToString(" ")))
        assertNull(words.decode("abandon abandon"))
        assertNotNull(words.decode("  " + words.encode(ByteArray(32)).joinToString("   ").uppercase() + " "))
    }

    @Test
    fun aNoteLocksAndUnlocks() {
        val made = Vault.create("correct horse".toCharArray(), words, fast)
        val note = "Privileged and confidential".toByteArray()
        val locked = made.vault.lock(note)
        assertTrue(Vault.isLocked(locked))
        assertFalse(locked.toString(Charsets.ISO_8859_1).contains("Privileged"))
        assertArrayEquals(note, made.vault.unlock(locked))
    }

    @Test
    fun thePasswordOpensTheVaultFromItsKeyFile() {
        val made = Vault.create("pw".toCharArray(), words, fast)
        val locked = made.vault.lock("x".toByteArray())
        val file = VaultKeyFile.fromBytes(made.keyFile.toBytes())
        assertArrayEquals("x".toByteArray(), Vault.unlock(file, "pw".toCharArray()).unlock(locked))
        try {
            Vault.unlock(file, "nope".toCharArray())
            fail("a wrong password opened the vault")
        } catch (e: VaultException) {
            assertEquals("That password is not right.", e.message)
        }
    }

    @Test
    fun theRecoveryPhraseOpensItWithoutThePassword() {
        val made = Vault.create("forgotten".toCharArray(), words, fast)
        val locked = made.vault.lock("secret".toByteArray())
        val recovered = Vault.recover(made.keyFile, made.recoveryPhrase.joinToString(" "), words)
        assertArrayEquals("secret".toByteArray(), recovered!!.unlock(locked))
        assertNull(Vault.recover(made.keyFile, words.encode(VaultCrypto.randomBytes(32)).joinToString(" "), words))
    }

    @Test
    fun changingThePasswordKeepsEveryNoteAndTheRecoveryPhrase() {
        val made = Vault.create("old".toCharArray(), words, fast)
        val notes = listOf("first".toByteArray(), ByteArray(0), ByteArray(VaultStreams.CHUNK + 4) { it.toByte() })
        val locked = notes.map(made.vault::lock)
        val changed = made.vault.changePassword(made.keyFile, "new".toCharArray(), fast)
        val restored = VaultKeyFile.fromBytes(changed.toBytes())
        Vault.unlock(restored, "new".toCharArray()).use { reopened ->
            locked.zip(notes).forEach { (sealed, note) -> assertArrayEquals(note, reopened.unlock(sealed)) }
            assertEquals(made.recoveryPhrase, reopened.readRecoveryCopy(made.recoveryCopy, words))
        }
        requireNotNull(Vault.recover(restored, made.recoveryPhrase.joinToString(" "), words)).use { recovered ->
            locked.zip(notes).forEach { (sealed, note) -> assertArrayEquals(note, recovered.unlock(sealed)) }
        }
        try {
            Vault.unlock(changed, "old".toCharArray())
            fail("the old password still opens it")
        } catch (e: VaultException) {
        }
    }

    @Test
    fun aKeyFileWithAnAbsurdIterationCountIsRefused() {
        val made = Vault.create("pw".toCharArray(), words, fast).keyFile
        for (count in listOf(0, -1, VaultKeyFile.MAX_ITERATIONS + 1, Int.MAX_VALUE)) {
            val tampered = VaultKeyFile(count, made.salt, made.byPassword, made.byRecovery).toBytes()
            try {
                VaultKeyFile.fromBytes(tampered)
                fail("a key file asking for $count rounds was accepted")
            } catch (e: VaultException) {
                assertEquals("The vault key file is damaged.", e.message)
            }
        }
        assertEquals(fast, VaultKeyFile.fromBytes(made.toBytes()).iterations)
    }

    @Test
    fun olderVaultsCanSaveOnlyTheirOwnRecoveryPhrase() {
        val made = Vault.create("legacy".toCharArray(), words, fast)
        val other = Vault.create("other".toCharArray(), words, fast)
        val file = VaultKeyFile.fromBytes(made.keyFile.toBytes())
        Vault.unlock(file, "legacy".toCharArray()).use { vault ->
            assertNull(vault.saveRecoveryCopy(file, other.recoveryPhrase.joinToString(" "), words))
            val copy = requireNotNull(vault.saveRecoveryCopy(file, made.recoveryPhrase.joinToString(" "), words))
            assertEquals(made.recoveryPhrase, vault.readRecoveryCopy(copy, words))
            try {
                other.vault.readRecoveryCopy(copy, words)
                fail("another vault could read the recovery copy")
            } catch (_: VaultException) {
            }
        }
    }

    @Test
    fun aChangedByteIsRefusedAndAnotherVaultCannotOpenIt() {
        val a = Vault.create("a".toCharArray(), words, fast).vault
        val b = Vault.create("b".toCharArray(), words, fast).vault
        val locked = a.lock("one".toByteArray())
        try {
            b.unlock(locked)
            fail("another vault opened the note")
        } catch (e: VaultException) {
        }
        val flipped = locked.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        try {
            a.unlock(flipped)
            fail("a changed note opened")
        } catch (e: VaultException) {
        }
    }

    @Test
    fun aClosedVaultOpensNothing() {
        val vault = Vault.create("p".toCharArray(), words, fast).vault
        val locked = vault.lock("z".toByteArray())
        vault.close()
        try {
            vault.unlock(locked)
            fail("a closed vault opened a note")
        } catch (e: VaultException) {
            assertEquals("The vault is locked.", e.message)
        }
    }

    @Test
    fun aLargeNoteStreamsThroughManyChunks() {
        val vault = Vault.create("p".toCharArray(), words, fast).vault
        val note = ByteArray(VaultStreams.CHUNK * 3 + 123) { (it * 31).toByte() }
        val locked = java.io.ByteArrayOutputStream()
        vault.lockingStream(locked).use { out -> note.toList().chunked(10_000).forEach { out.write(it.toByteArray()) } }
        assertArrayEquals(note, vault.unlockingStream(java.io.ByteArrayInputStream(locked.toByteArray())).use { it.readBytes() })
    }

    @Test
    fun aNoteExactlyOneChunkLongAndAnEmptyOneBothOpen() {
        val vault = Vault.create("p".toCharArray(), words, fast).vault
        for (size in listOf(0, VaultStreams.CHUNK, VaultStreams.CHUNK * 2)) {
            val note = ByteArray(size) { 7 }
            assertArrayEquals("size $size", note, vault.unlock(vault.lock(note)))
        }
    }

    @Test
    fun aNoteCutShortOrMissingAChunkIsRefused() {
        val vault = Vault.create("p".toCharArray(), words, fast).vault
        val note = ByteArray(VaultStreams.CHUNK * 2 + 5) { 1 }
        val locked = vault.lock(note)
        for (cut in listOf(locked.size - 1, locked.size - 40, locked.size / 2)) {
            try {
                vault.unlock(locked.copyOf(cut))
                fail("a note cut to $cut bytes opened")
            } catch (e: Exception) {
                assertTrue(e is VaultException || e is java.io.EOFException)
            }
        }
    }
    @Test
    fun stalledEncryptedStreamsAreRefusedAtEveryBoundary() {
        Vault.fromKey(ByteArray(32) { it.toByte() }).use { vault ->
            val sealed = vault.lock(ByteArray(100_000) { 7 })
            // Header, nonce prefix, chunk length and chunk data.
            for (stop in listOf(0, 67, 75, 79)) {
                val source = sealed.inputStream()
                val stalled = object : java.io.InputStream() {
                    var offset = 0
                    override fun read(): Int = source.read().also { if (it >= 0) offset++ }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (offset >= stop) return 0
                        return source.read(b, off, minOf(len, stop - offset)).also { if (it > 0) offset += it }
                    }
                }
                try {
                    stalled.use { vault.unlockingStream(it).use { opened -> opened.readBytes() } }
                    fail("A stalled stream at $stop was accepted")
                } catch (_: Exception) {
                }
            }
        }
    }

    @Test
    fun failedStreamOpeningClosesTheSource() {
        Vault.fromKey(ByteArray(32) { it.toByte() }).use { vault ->
            val sealed = vault.lock("private".toByteArray())
            // The wrapped key is complete, but the nonce prefix is missing.
            val source = object : java.io.ByteArrayInputStream(sealed.copyOf(67)) {
                var closed = false
                override fun close() {
                    closed = true
                    super.close()
                }
            }
            try {
                vault.unlockingStream(source).close()
                fail("A truncated header was accepted")
            } catch (_: Exception) {
            }
            assertTrue(source.closed)
        }
    }

}
