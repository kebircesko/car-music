package al.car.music

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.util.Date

/** Keeps the last crash on the device, so problems on the head unit can be diagnosed without USB. */
object CrashLog {
    private fun file(context: Context) = File(context.filesDir, "last-crash.txt")

    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                file(context)
                    .writeText(
                        "${Date()} · ${BuildConfig.VERSION_NAME} · API ${Build.VERSION.SDK_INT}\n" +
                            error.stackTraceToString().take(6000)
                    )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Also asks Android (11+) about freezes and system kills the app itself cannot observe. */
    fun report(context: Context): String {
        val parts = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            context
                .getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, 0, 20)
                .forEach {
                    val reason =
                        when (it.reason) {
                            ApplicationExitInfo.REASON_ANR -> "FREEZE (ANR)"
                            ApplicationExitInfo.REASON_CRASH -> "CRASH"
                            ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH (native)"
                            ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW MEMORY"
                            else -> null
                        }
                    if (reason != null && parts.size < 5)
                        parts += "${Date(it.timestamp)} · $reason\n${it.description.orEmpty()}"
                }
        }
        runCatching { file(context).takeIf { it.isFile }?.let { parts += it.readText() } }
        return parts.joinToString("\n\n")
    }
}
