package fr.peher.zikpr.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ZikprApiException(
    val statusCode: Int,
    message: String
) : IOException(message) {
    val isUnauthorized: Boolean get() = statusCode == 401
}

@Serializable
private data class ErrorBody(val error: String? = null)

class ZikprApi(
    private val sessionStore: SessionStore
) {
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(Interceptor { chain ->
            val original = chain.request()
            val token = sessionStore.current.token
            val req = if (token.isNotBlank() && original.header("Authorization") == null) {
                original.newBuilder()
                    .header("Authorization", "Bearer $token")
                    .build()
            } else {
                original
            }
            chain.proceed(req)
        })
        .build()

    private val okHttpDownloadClient: OkHttpClient = okHttpClient.newBuilder()
        .readTimeout(120, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun baseHttpUrl(overrideUrl: String? = null): HttpUrl {
        val raw = SessionStore.normalizeUrl(overrideUrl ?: sessionStore.current.serverUrl)
        return raw.toHttpUrlOrNull()
            ?: throw ZikprApiException(0, "URL du serveur invalide : $raw")
    }

    fun audioUrl(trackPath: String): String {
        return baseHttpUrl().newBuilder()
            .addPathSegments("api/audio")
            .addQueryParameter("path", trackPath)
            .build()
            .toString()
    }

    fun coverUrl(coverOrTrackPath: String, size: Int = 400): String? {
        if (coverOrTrackPath.isBlank()) return null
        return baseHttpUrl().newBuilder()
            .addPathSegments("api/cover")
            .addQueryParameter("path", coverOrTrackPath)
            .addQueryParameter("size", size.toString())
            .build()
            .toString()
    }

    private suspend inline fun <reified T> getJson(
        pathSegments: String,
        query: Map<String, String> = emptyMap(),
        overrideBaseUrl: String? = null
    ): T {
        val urlBuilder = baseHttpUrl(overrideBaseUrl).newBuilder()
            .addPathSegments(pathSegments.trimStart('/'))
        query.forEach { (k, v) ->
            if (v.isNotEmpty()) urlBuilder.addQueryParameter(k, v)
        }
        val req = Request.Builder().url(urlBuilder.build()).get().build()
        return executeJson(req)
    }

    private suspend inline fun <reified Req, reified Res> postJson(
        pathSegments: String,
        body: Req,
        overrideBaseUrl: String? = null
    ): Res {
        val url = baseHttpUrl(overrideBaseUrl).newBuilder()
            .addPathSegments(pathSegments.trimStart('/'))
            .build()
        val payload = json.encodeToString(body).toRequestBody(jsonMediaType)
        val req = Request.Builder().url(url).post(payload).build()
        return executeJson(req)
    }

    private suspend inline fun <reified T> executeJson(request: Request): T {
        val call = okHttpClient.newCall(request)
        val rawBody = suspendCancellableCoroutine<String> { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        val text = res.body?.string().orEmpty()
                        if (!res.isSuccessful) {
                            val serverMsg = runCatching {
                                json.decodeFromString<ErrorBody>(text).error
                            }.getOrNull()
                            val msg = serverMsg?.takeIf { it.isNotBlank() }
                                ?: when (res.code) {
                                    401 -> "Session expirée ou identifiants invalides"
                                    404 -> "Ressource introuvable"
                                    else -> "Erreur serveur HTTP ${res.code}"
                                }
                            if (cont.isActive) {
                                cont.resumeWithException(ZikprApiException(res.code, msg))
                            }
                        } else if (cont.isActive) {
                            cont.resume(text)
                        }
                    }
                }
            })
        }
        return withContext(Dispatchers.Default) {
            json.decodeFromString<T>(rawBody)
        }
    }

    suspend fun login(serverUrl: String, username: String, password: String): LoginResponse {
        val res: LoginResponse = postJson(
            pathSegments = "api/auth/login",
            body = LoginRequest(username = username.trim(), password = password),
            overrideBaseUrl = serverUrl
        )
        val token = res.token
        if (token.isNullOrBlank()) {
            throw ZikprApiException(401, res.error ?: "Jeton d'authentification manquant")
        }
        sessionStore.saveSession(serverUrl, token, res.user)
        return res
    }

    suspend fun checkAuthMe(overrideUrl: String? = null): AuthMeResponse =
        getJson("api/auth/me", overrideBaseUrl = overrideUrl)

    suspend fun logout() {
        runCatching {
            val url = baseHttpUrl().newBuilder().addPathSegments("api/auth/logout").build()
            val req = Request.Builder().url(url).post("{}".toRequestBody(jsonMediaType)).build()
            withContext(Dispatchers.IO) {
                okHttpClient.newCall(req).execute().close()
            }
        }
        sessionStore.clearAuth()
    }

    suspend fun getAlbums(
        sort: String = "recent",
        query: String = "",
        genre: String = "",
        letter: String = "",
        page: Int = 1,
        perPage: Int = 48
    ): AlbumsResponse = getJson(
        "api/albums",
        buildMap {
            put("sort", sort)
            put("page", page.toString())
            put("per_page", perPage.toString())
            if (query.isNotBlank()) put("q", query)
            if (genre.isNotBlank()) put("genre", genre)
            if (letter.isNotBlank()) put("letter", letter)
        }
    )

    suspend fun getAlbumsIndex(): AlbumsIndexResponse = getJson("api/albums/index")

    suspend fun getAlbumDetail(artist: String, album: String): AlbumDetailResponse =
        getJson("api/album", mapOf("artist" to artist, "album" to album))

    suspend fun getArtistsIndex(): ArtistsIndexResponse = getJson("api/artists/index")

    suspend fun getArtists(
        query: String = "",
        letter: String = "",
        page: Int = 1,
        perPage: Int = 80
    ): ArtistsResponse = getJson(
        "api/artists",
        buildMap {
            put("page", page.toString())
            put("per_page", perPage.toString())
            if (query.isNotBlank()) put("q", query)
            if (letter.isNotBlank()) put("letter", letter)
        }
    )

    suspend fun getArtistDetail(artist: String): ArtistDetailResponse =
        getJson("api/artist", mapOf("artist" to artist))

    suspend fun search(query: String, limit: Int = 12): SearchResponse =
        getJson("api/search", mapOf("q" to query, "limit" to limit.toString()))

    suspend fun getQuickMix(kind: String, count: Int = 30): QuickMixResponse =
        getJson("api/quick-mix", mapOf("kind" to kind, "count" to count.toString()))

    suspend fun radioNext(seedPath: String, excludePaths: List<String>, limit: Int = 3): List<TrackDto> {
        val res: TracksResponse = postJson(
            "api/radio/next",
            RadioNextRequest(path = seedPath, excludePaths = excludePaths, limit = limit)
        )
        return res.tracks
    }

    suspend fun getSimilar(trackPath: String): SimilarResponse =
        getJson("api/similar", mapOf("path" to trackPath))

    suspend fun getLyrics(trackPath: String): LyricsResponse =
        getJson("api/lyrics", mapOf("path" to trackPath))

    suspend fun getPlaylists(): List<PlaylistDto> =
        getJson<PlaylistsResponse>("api/playlists").playlists

    suspend fun getPlaylistDetail(playlistId: Int): PlaylistDetailResponse =
        getJson("api/playlists/$playlistId")

    suspend fun getStarred(): StarredResponse = getJson("api/starred")

    suspend fun setStarred(itemType: String, itemKey: String, starred: Boolean) {
        if (starred) {
            val url = baseHttpUrl().newBuilder().addPathSegments("api/star").build()
            val payload = json.encodeToString(StarRequest(itemType, itemKey)).toRequestBody(jsonMediaType)
            val req = Request.Builder().url(url).post(payload).build()
            withContext(Dispatchers.IO) {
                okHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) throw ZikprApiException(res.code, "Impossible d'ajouter aux favoris")
                }
            }
        } else {
            val url = baseHttpUrl().newBuilder()
                .addPathSegments("api/star")
                .addQueryParameter("item_type", itemType)
                .addQueryParameter("item_key", itemKey)
                .build()
            val req = Request.Builder().url(url).delete().build()
            withContext(Dispatchers.IO) {
                okHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) throw ZikprApiException(res.code, "Impossible de retirer des favoris")
                }
            }
        }
    }

    suspend fun getRecent(limit: Int = 50): List<TrackDto> =
        getJson<TracksResponse>("api/recent", mapOf("limit" to limit.toString())).tracks

    suspend fun reportPlay(trackPath: String, client: String) {
        runCatching {
            val url = baseHttpUrl().newBuilder().addPathSegments("api/play").build()
            val payload = json.encodeToString(PlayRequest(trackPath, client)).toRequestBody(jsonMediaType)
            val req = Request.Builder().url(url).post(payload).build()
            withContext(Dispatchers.IO) {
                okHttpClient.newCall(req).execute().close()
            }
        }
    }

    suspend fun getAppVersion(): AppVersionResponse = getJson("api/app/version")

    fun appApkUrl(): String =
        baseHttpUrl().newBuilder().addPathSegments("api/app/apk").build().toString()

    suspend fun fetchBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val bytes = res.body?.bytes() ?: return@use null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }.getOrNull()
    }

    suspend fun downloadToFile(url: String, destination: File): Long = withContext(Dispatchers.IO) {
        val parent = destination.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        var attempt = 0
        while (true) {
            attempt++
            val tempFile = File(parent, "${destination.name}.part")
            val call = okHttpDownloadClient.newCall(Request.Builder().url(url).get().build())
            try {
                val response = suspendCancellableCoroutine<Response> { cont ->
                    cont.invokeOnCancellation { call.cancel() }
                    call.enqueue(object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (cont.isActive) cont.resumeWithException(e)
                        }

                        override fun onResponse(call: Call, response: Response) {
                            if (cont.isActive) {
                                cont.resume(response)
                            } else {
                                response.close()
                            }
                        }
                    })
                }
                response.use { res ->
                    if (!res.isSuccessful) {
                        throw ZikprApiException(res.code, "Échec du téléchargement HTTP ${res.code}")
                    }
                    val body = res.body ?: throw ZikprApiException(res.code, "Réponse vide")
                    body.byteStream().use { input ->
                        tempFile.outputStream().use { output ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }
                }
                if (destination.exists()) destination.delete()
                if (!tempFile.renameTo(destination)) {
                    tempFile.copyTo(destination, overwrite = true)
                    tempFile.delete()
                }
                return@withContext destination.length()
            } catch (ce: CancellationException) {
                call.cancel()
                tempFile.delete()
                throw ce
            } catch (io: IOException) {
                tempFile.delete()
                if (attempt >= 2) throw io
            } catch (t: Throwable) {
                tempFile.delete()
                throw t
            }
        }
        @Suppress("UNREACHABLE_CODE")
        destination.length()
    }
}
