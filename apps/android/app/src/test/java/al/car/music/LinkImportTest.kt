package al.car.music

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class LinkImportTest {
    @Test
    fun findsLinksAndConvertsCloudShares() {
        assertEquals(
            listOf("https://a.com/x.mp3", "http://b.com/y.mp4"),
            LinkImport.links("Shiko https://a.com/x.mp3\nhttp://b.com/y.mp4 https://a.com/x.mp3"),
        )
        assertEquals(
            "https://drive.google.com/uc?export=download&id=ABC",
            LinkImport.direct("https://drive.google.com/file/d/ABC/view?usp=sharing").toString(),
        )
        assertEquals(
            "https://www.dropbox.com/s/k/a.mp3?dl=1",
            LinkImport.direct("https://www.dropbox.com/s/k/a.mp3?dl=0").toString(),
        )
    }

    @Test
    fun downloadsFilesButNotPages() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/K%C3%ABnga.mp3"))
            server.enqueue(MockResponse().setHeader("Content-Type", "audio/mpeg").setBody("abc"))
            val link = server.url("/go").toString()
            var percent = 0
            val result =
                LinkImport.open(link, { percent = it }) { name, input ->
                    name to input.readBytes().decodeToString()
                }
            assertEquals("Kënga.mp3" to "abc", result)
            assertEquals(100, percent)
            // The laptop login must never reach other sites.
            assertNull(server.takeRequest().getHeader("Authorization"))

            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/octet-stream")
                    .setHeader("Content-Disposition", "attachment; filename=\"x\"; filename*=UTF-8''Va%20%2B.mp3")
                    .setBody("abc")
            )
            assertEquals("Va +.mp3", LinkImport.open(link) { name, _ -> name })

            server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>"))
            assertThrows(LinkImport.NotAFile::class.java) { LinkImport.open(link) { _, _ -> } }
            assertThrows(LinkImport.NotAFile::class.java) { LinkImport.open("jo link") { _, _ -> } }
        }
    }
}
