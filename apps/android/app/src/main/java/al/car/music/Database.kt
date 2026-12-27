package al.car.music

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Double,
    val size: Long,
    val sha256: String,
    val version: Long,
    val updatedAt: String,
    val hasArtwork: Boolean = false,
    val localPath: String? = null,
    val localSha256: String? = null,
    val artworkPath: String? = null,
    val favorite: Boolean = false,
    val remoteRemoved: Boolean = false,
    val downloadedBytes: Long = 0,
    val state: String = "pending",
    val error: String? = null,
    val loudnessGainDb: Double? = null,
    @ColumnInfo(defaultValue = "0") val addedAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val playCount: Long = 0,
    @ColumnInfo(defaultValue = "0") val lastPlayedAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val offlineExcluded: Boolean = false,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val songIds: String,
    val remote: Boolean = false,
)

@Dao
interface MusicDao {
    @Query("SELECT * FROM songs ORDER BY title COLLATE NOCASE")
    fun observeSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs ORDER BY title COLLATE NOCASE")
    suspend fun songs(): List<SongEntity>

    @Query("SELECT * FROM songs WHERE id=:id") suspend fun song(id: String): SongEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(song: SongEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveAll(songs: List<SongEntity>)

    @Query("UPDATE songs SET favorite=NOT favorite WHERE id=:id")
    suspend fun toggleFavorite(id: String)

    @Query("UPDATE songs SET downloadedBytes=:bytes,state=:state,error=:error WHERE id=:id")
    suspend fun progress(id: String, bytes: Long, state: String, error: String? = null)

    @Query(
        "UPDATE songs SET localPath=:path,localSha256=:sha,downloadedBytes=size,state='ready',error=NULL,artworkPath=:art WHERE id=:id"
    )
    suspend fun ready(id: String, path: String, sha: String, art: String?)

    @Query("UPDATE songs SET artworkPath=:path WHERE id=:id")
    suspend fun artwork(id: String, path: String)

    @Query("UPDATE songs SET playCount=playCount+1,lastPlayedAt=:at WHERE id=:id")
    suspend fun recordPlay(id: String, at: Long)

    @Query("UPDATE songs SET offlineExcluded=:excluded WHERE id=:id")
    suspend fun excludeOffline(id: String, excluded: Boolean)

    @Query("UPDATE songs SET localPath=NULL,localSha256=NULL,artworkPath=NULL,downloadedBytes=0,state='pending',error=NULL WHERE id=:id")
    suspend fun clearLocal(id: String)

    @Query("DELETE FROM songs WHERE id=:id") suspend fun delete(id: String)

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists") suspend fun playlists(): List<PlaylistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePlaylist(playlist: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id=:id") suspend fun deletePlaylist(id: String)

    @Query("DELETE FROM playlists WHERE remote=1") suspend fun clearRemotePlaylists()
}

@Database(entities = [SongEntity::class, PlaylistEntity::class], version = 3, exportSchema = true)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun music(): MusicDao
}

data class RemoteSong(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Double,
    val size: Long,
    val sha256: String,
    val version: Long,
    val updatedAt: String,
    val downloadEndpoint: String,
    val artworkEndpoint: String?,
    val loudnessGainDb: Double? = null,
)

data class RemotePlaylist(
    val id: String,
    val name: String,
    val songIds: List<String>,
    val updatedAt: String,
)

data class Manifest(
    val version: Long,
    val songs: List<RemoteSong>,
    val playlists: List<RemotePlaylist>,
    val totalBytes: Long,
    val generatedAt: String,
)

data class Tokens(val accessToken: String, val refreshToken: String)
