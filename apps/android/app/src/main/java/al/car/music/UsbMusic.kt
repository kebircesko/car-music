package al.car.music

import android.content.Context
import android.os.Build
import android.os.storage.StorageManager
import java.io.File

/** Reads USB sticks and SD cards directly, for head units without a file picker. */
object UsbMusic {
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

    fun find(context: Context): List<File> = roots(context).flatMap { audioIn(it) }

    fun audioIn(root: File): List<File> =
        root
            .walkTopDown()
            .maxDepth(10)
            .onEnter { it == root || (!it.name.startsWith(".") && it.name != "Android") }
            .filter { it.isFile && !it.name.startsWith(".") && LocalImport.isAudio(it.name, null) }
            .take(10000)
            .toList()
}
