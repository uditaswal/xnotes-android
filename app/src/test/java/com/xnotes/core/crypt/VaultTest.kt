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
        val locked = made.vault.lock("kept".toByteArray())
        val changed = made.vault.changePassword(made.keyFile, "new".toCharArray(), fast)
        assertArrayEquals("kept".toByteArray(), Vault.unlock(changed, "new".toCharArray()).unlock(locked))
        assertNotNull(Vault.recover(changed, made.recoveryPhrase.joinToString(" "), words))
        try {
            Vault.unlock(changed, "old".toCharArray())
            fail("the old password still opens it")
        } catch (e: VaultException) {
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
}
