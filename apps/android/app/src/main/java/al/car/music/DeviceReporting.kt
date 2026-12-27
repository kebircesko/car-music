package al.car.music

import android.os.Build
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class DeviceReport(
    val id: String,
    val name: String,
    val appVersion: String,
    val androidVersion: Int,
    val downloadedSongs: Int,
    val totalSongs: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val lastSyncAt: String?,
)

suspend fun CarMusicApp.reportDevice() {
    withTimeoutOrNull(5000) {
        withContext(Dispatchers.IO) {
            // Decrypting the token can be slow on head units: never on the main thread.
            if (settings.baseUrl.isBlank() || settings.refreshToken.isBlank()) return@withContext
            runCatching {
                val songs = db.music().songs().filter { !it.remoteRemoved && !it.isLocal }
                val downloaded =
                    songs.filter {
                        it.localSha256 == it.sha256 &&
                            it.localPath?.let { path ->
                                File(path).isFile && File(path).length() == it.size
                            } == true
                    }
                network
                    .api()
                    .report(
                        DeviceReport(
                            settings.deviceId,
                            settings.deviceName,
                            BuildConfig.VERSION_NAME,
                            Build.VERSION.SDK_INT,
                            downloaded.size,
                            songs.size,
                            downloaded.sumOf { it.size },
                            songs.sumOf { it.size },
                            settings.lastSyncAt.takeIf { it.isNotBlank() },
                        )
                    )
            }
        }
    }
}
