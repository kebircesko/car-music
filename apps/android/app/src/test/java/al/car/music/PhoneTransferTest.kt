package al.car.music

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PhoneTransferTest {
    private val bytes = ByteArray(3_000_000) { (it % 251).toByte() }
    private val file = File.createTempFile("song", ".mp3").apply { writeBytes(bytes); deleteOnExit() }
    private val song = PhoneSong("abc123", "Kënga ime", bytes.size.toLong())

    @Test
    fun carCopiesSongsWithTheCode() {
        val given = CopyOnWriteArrayList<String>()
        PhoneGive(listOf(song to file), 0) { given += it }.use { phone ->
            val url = "http://127.0.0.1:${phone.port}/"
            assertEquals(listOf(song), PhoneTake.songs(url, phone.code))
            assertArrayEquals(bytes, PhoneTake.song(url, phone.code, song) { it.readBytes() })
            assertThrows(java.io.IOException::class.java) {
                PhoneTake.song(url, phone.code, song.copy(sha = "../x")) { it.readBytes() }
            }
        }
        assertEquals(listOf("Kënga ime"), given)
    }

    @Test
    fun guessingTheCodeLocksTheWindow() {
        PhoneGive(listOf(song to file), 0).use { phone ->
            val url = "http://127.0.0.1:${phone.port}/"
            repeat(10) {
                assertThrows(PhoneTake.WrongCode::class.java) { PhoneTake.songs(url, "wrong") }
            }
            assertThrows(PhoneTake.WrongCode::class.java) { PhoneTake.songs(url, phone.code) }
        }
    }
}
