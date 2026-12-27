package al.car.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerDiscoveryTest {
    @Test
    fun scansOwnNetworkWithoutItself() {
        val hosts = ServerDiscovery.candidates(listOf("192.168.43.10"))
        assertEquals(253, hosts.size)
        assertTrue("192.168.43.1" in hosts)
        assertFalse("192.168.43.10" in hosts)
    }

    @Test
    fun recognizesAudioFiles() {
        assertTrue(LocalImport.isAudio("Kenga.MP3", null))
        assertTrue(LocalImport.isAudio("x", "audio/mpeg"))
        assertFalse(LocalImport.isAudio("cover.jpg", "image/jpeg"))
    }
}
