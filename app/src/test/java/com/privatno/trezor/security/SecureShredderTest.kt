package com.privatno.trezor.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SecureShredderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun shredAndDeleteRemovesFileCleanly() {
        val f = File(tempFolder.root, "secret.enc")
        f.writeBytes(ByteArray(128_000) { 0x42 })
        assertTrue(f.exists())

        val ok = SecureFileShredder.shredAndDelete(f, secureEnabled = true)
        assertTrue(ok)
        assertFalse(f.exists())
    }
}
