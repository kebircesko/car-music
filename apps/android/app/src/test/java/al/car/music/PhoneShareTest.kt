package al.car.music

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneShareTest {
    private fun mp3(vararg bytes: Int) =
        PhoneShare.isMp3(bytes.map { it.toByte() }.toByteArray().inputStream())

    @Test
    fun recognizesOnlyMp3() {
        assertTrue(mp3('I'.code, 'D'.code, '3'.code))
        assertTrue(mp3(0xFF, 0xFB, 0x90))
        assertTrue(mp3(0xFF, 0xF3, 0x90))
        assertFalse(mp3(0xFF, 0xF1, 0x50)) // AAC
        assertFalse(mp3(0, 0, 0)) // MP4
        assertFalse(mp3(0x1A, 0x45, 0xDF)) // WebM
        assertFalse(mp3())
    }

    @Test
    fun printUsesTheMiddleOfTheFile() {
        val a = ByteArray(200_001) { (it % 251).toByte() }
        val expected =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(a.copyOfRange(100_000, 165_536))
                .joinToString("") { "%02x".format(it) }
        org.junit.Assert.assertEquals(
            expected,
            PhoneShare.middlePrint(a.inputStream(), a.size.toLong()),
        )
    }
}
