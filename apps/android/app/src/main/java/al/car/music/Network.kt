package al.car.music

import com.google.gson.Gson
import java.util.concurrent.TimeUnit
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*

data class PushPoll(val deviceId: String, val lastSyncAt: String)

data class PushAnswer(val start: Boolean)

interface MusicApi {
    @POST("api/devices/report")
    suspend fun report(@Body report: DeviceReport): retrofit2.Response<Unit>

    @POST("api/auth/login") suspend fun login(@Body credentials: Map<String, String>): Tokens

    @POST("api/auth/pair") suspend fun pair(@Body code: Map<String, String>): Tokens

    @POST("api/phone/offer")
    suspend fun offer(@Body offer: SongOffer): retrofit2.Response<Unit>

    @GET("api/phone/wanted")
    suspend fun wanted(@Query("deviceId") deviceId: String): retrofit2.Response<WantedSongs>

    @POST("api/phone/done")
    suspend fun done(@Body result: SongDone): retrofit2.Response<Unit>

    @POST("api/push/poll")
    suspend fun pushPoll(@Body poll: PushPoll): retrofit2.Response<PushAnswer>

    @GET("api/sync/manifest")
    suspend fun manifest(@Header("If-None-Match") etag: String?): retrofit2.Response<Manifest>
}

class Network(private val settings: Settings) {
    private val refreshClient = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    private val refreshLock = Any()
    val client: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val token =
                    if (chain.request().url.encodedPath.startsWith("/api/auth/")) ""
                    else settings.accessToken
                val request =
                    chain
                        .request()
                        .newBuilder()
                        .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
                        .build()
                chain.proceed(request)
            }
            .authenticator { _, response ->
                if (
                    response.request.url.encodedPath.contains("/auth/") ||
                        response.priorResponse != null ||
                        response.request.url.resolve("/") !=
                            settings.baseUrl.toHttpUrlOrNull()?.resolve("/")
                )
                    null
                else
                    synchronized(refreshLock) {
                        val current = settings.accessToken
                        if (
                            response.request.header("Authorization") != "Bearer $current" &&
                                current.isNotBlank()
                        )
                            response.request
                                .newBuilder()
                                .header("Authorization", "Bearer $current")
                                .build()
                        else {
                            try {
                                val body =
                                    Gson()
                                        .toJson(mapOf("refreshToken" to settings.refreshToken))
                                        .toRequestBody("application/json".toMediaType())
                                refreshClient
                                    .newCall(
                                        Request.Builder()
                                            .url(settings.baseUrl + "api/auth/refresh")
                                            .post(body)
                                            .build()
                                    )
                                    .execute()
                                    .use { refreshed ->
                                        if (!refreshed.isSuccessful) {
                                            if (refreshed.code == 401) settings.logout()
                                            null
                                        } else {
                                            val tokens =
                                                Gson()
                                                    .fromJson(
                                                        refreshed.body!!.string(),
                                                        Tokens::class.java,
                                                    )
                                            settings.saveTokens(tokens)
                                            response.request
                                                .newBuilder()
                                                .header(
                                                    "Authorization",
                                                    "Bearer ${tokens.accessToken}",
                                                )
                                                .build()
                                        }
                                    }
                            } catch (_: Exception) {
                                null
                            }
                        }
                    }
            }
            .build()

    fun api(): MusicApi =
        Retrofit.Builder()
            .baseUrl(settings.baseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(MusicApi::class.java)
}
