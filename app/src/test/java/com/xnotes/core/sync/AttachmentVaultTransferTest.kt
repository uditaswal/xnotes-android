package com.xnotes.core.sync

import com.xnotes.core.crypt.Vault
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class AttachmentVaultTransferTest {
    @Test fun encryptedAttachmentOpensWithTheSameVault() {
        val bytes = ByteArray(150_000) { (it * 31).toByte() }
        val encrypted = ByteArrayOutputStream()
        Vault.fromKey(ByteArray(32) { it.toByte() }).use { vault ->
            AttachmentVaultTransfer.encrypt(vault, ByteArrayInputStream(bytes), encrypted)
            assertFalse(encrypted.toByteArray().contentEquals(bytes))
            val restored = ByteArrayOutputStream()
            AttachmentVaultTransfer.decrypt(vault, ByteArrayInputStream(encrypted.toByteArray()), restored)
            assertArrayEquals(bytes, restored.toByteArray())
        }
    }

    @Test fun truncatedEncryptedAttachmentIsRejected() {
        val encrypted = ByteArrayOutputStream()
        Vault.fromKey(ByteArray(32) { it.toByte() }).use { vault ->
            AttachmentVaultTransfer.encrypt(vault, ByteArrayInputStream(ByteArray(150_000)), encrypted)
            val bytes = encrypted.toByteArray()
            assertThrows(Exception::class.java) {
                AttachmentVaultTransfer.decrypt(vault, ByteArrayInputStream(bytes.copyOf(bytes.size - 1)), ByteArrayOutputStream())
            }
        }
    }

    @Test fun cancellationStopsBeforeTheTransferCompletes() {
        Vault.fromKey(ByteArray(32) { it.toByte() }).use { vault ->
            assertThrows(Stopped::class.java) {
                AttachmentVaultTransfer.encrypt(vault, ByteArrayInputStream(ByteArray(1024)), ByteArrayOutputStream()) { true }
            }
        }
    }
}
