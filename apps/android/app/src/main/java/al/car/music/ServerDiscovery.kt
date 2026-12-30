package al.car.music

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request

/** Finds the laptop on the current Wi-Fi/hotspot, so nobody has to type an IP address. */
object ServerDiscovery {
    const val PORT = 3000

    fun candidates(ownAddresses: List<String>): List<String> =
        ownAddresses
            .flatMap { own ->
                val prefix = own.substringBeforeLast('.')
                (1..254).map { "$prefix.$it" }
            }
            .distinct()
            .filter { it !in ownAddresses }

    /** Wi-Fi/hotspot/cable first: mobile-data addresses are not reachable from a phone. */
    fun ownAddresses(): List<String> =
        NetworkInterface.getNetworkInterfaces()
            ?.toList()
            .orEmpty()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .sortedBy { if (it.name.startsWith("wl") || it.name.startsWith("ap")) 0 else if (it.name.startsWith("eth")) 1 else 2 }
            .flatMap { it.inetAddresses.toList() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }

    suspend fun find(savedUrl: String): List<String> =
        scan(
            listOf(savedUrl).filter { it.startsWith("http") } +
                candidates(ownAddresses()).map { "http://$it:$PORT/" },
            "\"app\":\"car-music\"",
        )

    /** Phones that have "give to the car" open right now. */
    suspend fun phones(): List<String> =
        scan(candidates(ownAddresses()).map { "http://$it:${PhoneGive.PORT}/" }, PhoneGive.HELLO)

    private suspend fun scan(urls: List<String>, marker: String): List<String> = coroutineScope {
        val client =
            OkHttpClient.Builder()
                .connectTimeout(700, TimeUnit.MILLISECONDS)
                .callTimeout(2, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build()
        val permits = Semaphore(48)
        try {
            urls
                .distinct()
                .map { url -> async(Dispatchers.IO) { permits.withPermit { url.takeIf { isServer(client, it, marker) } } } }
                .awaitAll()
                .filterNotNull()
        } finally {
            client.dispatcher.executorService.shutdown()
        }
    }

    private fun isServer(client: OkHttpClient, url: String, marker: String) =
        runCatching {
                client.newCall(Request.Builder().url(url + "health").build()).execute().use {
                    it.isSuccessful && it.peekBody(1024).string().contains(marker)
                }
            }
            .getOrDefault(false)
}
