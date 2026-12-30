package net.reticulum.wardrive.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TokenVaultTest {
    /** Stands in for the Keystore: reversible, and obviously not the plain text. */
    private class FakeCipher : TokenCipher {
        override fun encrypt(plain: ByteArray) = plain.reversedArray() + byteArrayOf(42)
        override fun decrypt(blob: ByteArray): ByteArray {
            require(blob.isNotEmpty() && blob.last() == 42.toByte()) { "damaged" }
            return blob.copyOf(blob.size - 1).reversedArray()
        }
    }

    private val vault = TokenVault(FakeCipher())

    @Test fun roundTripsAndDoesNotStoreThePlainToken() {
        val sealed = vault.seal("wd_secret-token-123")
        assertFalse(sealed.contains("secret"))
        assertEquals("wd_secret-token-123", vault.open(sealed))
    }

    @Test fun nothingStoredOrDamagedDataGivesNull() {
        assertNull(vault.open(null))
        assertNull(vault.open(""))
        assertNull(vault.open("!!not base64!!"))
        assertNull(vault.open(java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))))
    }
}
