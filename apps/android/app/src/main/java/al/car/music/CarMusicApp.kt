package al.car.music

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

class CarMusicApp : Application() {
    lateinit var db: MusicDatabase
        private set

    lateinit var settings: Settings
        private set

    lateinit var network: al.car.music.Network
        private set

    val speed by lazy { SpeedSource(this) }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        db =
            Room.databaseBuilder(this, MusicDatabase::class.java, "car-music.sqlite")
                .addMigrations(
                    object : androidx.room.migration.Migration(1, 2) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE songs ADD COLUMN loudnessGainDb REAL")
                        }
                    },
                    object : androidx.room.migration.Migration(2, 3) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE songs ADD COLUMN addedAt INTEGER NOT NULL DEFAULT 0")
                            db.execSQL("ALTER TABLE songs ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0")
                            db.execSQL("ALTER TABLE songs ADD COLUMN lastPlayedAt INTEGER NOT NULL DEFAULT 0")
                            db.execSQL("ALTER TABLE songs ADD COLUMN offlineExcluded INTEGER NOT NULL DEFAULT 0")
                        }
                    }
                )
                .build()
        settings = Settings(this)
        network = al.car.music.Network(settings)
        scope.launch { runCatching { SyncScheduler.schedule(this@CarMusicApp) } }
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                // Capabilities change constantly (signal strength); sync once per usable network.
                private var synced: Network? = null

                override fun onLost(network: Network) {
                    if (synced == network) synced = null
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities,
                ) {
                    val usable =
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                            (settings.metered ||
                                capabilities.hasCapability(
                                    NetworkCapabilities.NET_CAPABILITY_NOT_METERED
                                ))
                    if (!usable) synced = null
                    else if (synced != network) {
                        synced = network
                        runCatching { SyncScheduler.now(this@CarMusicApp) }
                    }
                }
            }
        // Android 11 can throw here because of a known system bug; periodic sync still works.
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }
    }
}

val Context.musicApp
    get() = applicationContext as CarMusicApp

object SyncScheduler {
    const val TAG = "music-sync"

    private fun constraints(context: Context) =
        Constraints.Builder()
            .setRequiredNetworkType(
                if (context.musicApp.settings.metered) NetworkType.CONNECTED
                else NetworkType.UNMETERED
            )
            .setRequiresStorageNotLow(true)
            .build()

    fun schedule(context: Context) {
        val settings = context.musicApp.settings
        if (settings.paused || settings.baseUrl.isBlank() || settings.refreshToken.isBlank()) return
        val work =
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints(context))
                .addTag(TAG)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(
                "periodic-music-sync",
                ExistingPeriodicWorkPolicy.UPDATE,
                work,
            )
    }

    fun now(context: Context) {
        val settings = context.musicApp.settings
        if (settings.paused || settings.baseUrl.isBlank() || settings.refreshToken.isBlank()) return
        val work =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints(context))
                .addTag(TAG)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("manual-music-sync", ExistingWorkPolicy.KEEP, work)
    }

    /**
     * "Send to car" pressed in the panel. The server has just answered, so no network condition:
     * a hotspot counts as metered and would otherwise block the download.
     */
    fun pushed(context: Context) {
        context.musicApp.settings.paused = false
        schedule(context)
        val work =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .addTag(TAG)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("pushed-music-sync", ExistingWorkPolicy.REPLACE, work)
    }

    fun pause(context: Context) {
        context.musicApp.settings.paused = true
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
    }

    fun resume(context: Context) {
        context.musicApp.settings.paused = false
        schedule(context)
        now(context)
    }
}
