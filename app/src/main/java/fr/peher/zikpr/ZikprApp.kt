package fr.peher.zikpr

import android.app.Application
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import fr.peher.zikpr.data.OfflineCacheManager
import fr.peher.zikpr.data.PlaybackQueueStore
import fr.peher.zikpr.data.SessionStore
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.data.ZikprApi
import fr.peher.zikpr.playback.PlaybackController
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class AppContainer(val app: Application) {
    val sessionStore = SessionStore(app)
    val api = ZikprApi(sessionStore)
    val offlineCache = OfflineCacheManager(app, api)
    val playbackQueueStore = PlaybackQueueStore(app)
    val trackRegistry = ConcurrentHashMap<String, TrackDto>()
    val starredPaths = ConcurrentHashMap.newKeySet<String>()

    val imageLoader: ImageLoader = ImageLoader.Builder(app)
        .okHttpClient(api.okHttpClient)
        .memoryCache {
            MemoryCache.Builder(app)
                .maxSizePercent(0.20)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(File(app.cacheDir, "coil_covers"))
                .maxSizeBytes(128L * 1024L * 1024L)
                .build()
        }
        .crossfade(true)
        .build()

    val playbackController by lazy {
        PlaybackController(app, this)
    }

    fun registerTracks(tracks: List<TrackDto>) {
        tracks.forEach { t ->
            trackRegistry[t.path] = t
            if (t.starred) starredPaths.add(t.path)
        }
    }

    fun updateStarredPath(path: String, starred: Boolean) {
        if (starred) starredPaths.add(path) else starredPaths.remove(path)
        trackRegistry[path]?.let { existing ->
            trackRegistry[path] = existing.copy(starred = starred)
        }
    }
}

class ZikprApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
