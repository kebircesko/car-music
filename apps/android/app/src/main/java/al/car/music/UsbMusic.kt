package al.car.music

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.storage.StorageManager
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Reads USB sticks and SD cards directly, for head units without a file picker. */
object UsbMusic {
    data class Found(val songs: List<File>, val videos: List<File>)

    private fun roots(context: Context): List<File> {
        val roots = mutableListOf<File>()
        if (Build.VERSION.SDK_INT >= 30)
            runCatching {
                context
                    .getSystemService(StorageManager::class.java)
                    .storageVolumes
                    .filter { it.isRemovable }
                    .mapNotNullTo(roots) { it.directory }
            }
        File("/storage")
            .listFiles()
            ?.filterTo(roots) { it.isDirectory && it.name !in setOf("emulated", "self") }
        File("/mnt")
            .listFiles()
            ?.filterTo(roots) { it.isDirectory && it.name.startsWith("usb", ignoreCase = true) }
        // The same stick can be visible under two paths.
        return roots.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.path) }
    }

    fun find(context: Context): Found {
        val roots = roots(context)
        var files = roots.flatMap { mediaIn(it) }
        if (files.isEmpty() && roots.isNotEmpty() && Build.VERSION.SDK_INT >= 30) {
            // Android 11+ hides files from apps until the media scanner has seen them.
            scan(context, roots)
            files = roots.flatMap { mediaIn(it) }
        }
        val (songs, videos) = files.partition { LocalImport.isAudio(it.name, null) }
        return Found(songs, videos)
    }

    private fun scan(context: Context, roots: List<File>) {
        val done = CountDownLatch(roots.size)
        MediaScannerConnection.scanFile(context, roots.map { it.path }.toTypedArray(), null) { _, _ ->
            done.countDown()
        }
        done.await(30, TimeUnit.SECONDS)
    }

    fun mediaIn(root: File): List<File> =
        root
            .walkTopDown()
            .maxDepth(10)
            .onEnter { it == root || (!it.name.startsWith(".") && it.name != "Android") }
            .filter {
                it.isFile &&
                    !it.name.startsWith(".") &&
                    (LocalImport.isAudio(it.name, null) || LocalImport.isVideo(it.name, null))
            }
            .take(10000)
            .toList()
}
