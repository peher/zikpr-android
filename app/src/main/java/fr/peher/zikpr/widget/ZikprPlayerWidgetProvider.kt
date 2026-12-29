package fr.peher.zikpr.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import fr.peher.zikpr.MainActivity
import fr.peher.zikpr.R
import fr.peher.zikpr.playback.ZikprMediaLibraryService
import java.io.File
import java.io.FileOutputStream

class ZikprPlayerWidgetProvider : AppWidgetProvider() {

    private enum class LayoutMode(val layoutRes: Int) {
        COMPACT(R.layout.widget_player_compact),
        MEDIUM(R.layout.widget_player),
        LARGE(R.layout.widget_player_large)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = readSnapshot(context)
        val cover = loadCachedCover(context, snapshot.path)
        for (id in appWidgetIds) {
            val mode = resolveLayoutMode(appWidgetManager.getAppWidgetOptions(id))
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context, mode, snapshot, cover))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val snapshot = readSnapshot(context)
        val cover = loadCachedCover(context, snapshot.path)
        val mode = resolveLayoutMode(newOptions)
        appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, mode, snapshot, cover))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        val mainExecutor = ContextCompat.getMainExecutor(appContext)
        val token = SessionToken(appContext, ComponentName(appContext, ZikprMediaLibraryService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()

        future.addListener({
            val controller = runCatching { future.get() }.getOrNull()
            if (controller == null) {
                pendingResult.finish()
                return@addListener
            }

            fun runCustom(customAction: String) {
                val cmdFuture = controller.sendCustomCommand(
                    SessionCommand(customAction, Bundle.EMPTY),
                    Bundle.EMPTY
                )
                cmdFuture.addListener({
                    runCatching { controller.release() }
                    pendingResult.finish()
                }, mainExecutor)
            }

            try {
                when (action) {
                    ACTION_PREV -> {
                        if (controller.currentPosition > 3500L || !controller.hasPreviousMediaItem()) {
                            controller.seekTo(0L)
                        } else {
                            controller.seekToPreviousMediaItem()
                        }
                        controller.release()
                        pendingResult.finish()
                    }

                    ACTION_NEXT -> {
                        if (controller.hasNextMediaItem()) {
                            controller.seekToNextMediaItem()
                        }
                        controller.release()
                        pendingResult.finish()
                    }

                    ACTION_PLAY_PAUSE -> {
                        when {
                            controller.isPlaying -> {
                                controller.pause()
                                controller.release()
                                pendingResult.finish()
                            }

                            controller.mediaItemCount > 0 -> {
                                controller.play()
                                controller.release()
                                pendingResult.finish()
                            }

                            else -> runCustom(ZikprMediaLibraryService.ACTION_WIDGET_RESUME_OR_MIX)
                        }
                    }

                    ACTION_TOGGLE_STAR -> runCustom(ZikprMediaLibraryService.ACTION_TOGGLE_STAR)
                    ACTION_PLAY_SIMILAR -> runCustom(ZikprMediaLibraryService.ACTION_PLAY_SIMILAR)
                    ACTION_SHUFFLE_MIX -> runCustom(ZikprMediaLibraryService.ACTION_PLAY_RANDOM_MIX)
                    ACTION_TOGGLE_AUTO_DJ -> runCustom(ZikprMediaLibraryService.ACTION_TOGGLE_AUTO_DJ)

                    else -> {
                        controller.release()
                        pendingResult.finish()
                    }
                }
            } catch (_: Throwable) {
                runCatching { controller.release() }
                pendingResult.finish()
            }
        }, mainExecutor)
    }

    private data class WidgetSnapshot(
        val path: String,
        val title: String,
        val artist: String,
        val album: String,
        val queueLabel: String,
        val isPlaying: Boolean,
        val isStarred: Boolean,
        val autoDjEnabled: Boolean,
        val positionMs: Long,
        val durationMs: Long
    )

    companion object {
        const val ACTION_PREV = "fr.peher.zikpr.widget.ACTION_PREV"
        const val ACTION_PLAY_PAUSE = "fr.peher.zikpr.widget.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "fr.peher.zikpr.widget.ACTION_NEXT"
        const val ACTION_TOGGLE_STAR = "fr.peher.zikpr.widget.ACTION_TOGGLE_STAR"
        const val ACTION_PLAY_SIMILAR = "fr.peher.zikpr.widget.ACTION_PLAY_SIMILAR"
        const val ACTION_SHUFFLE_MIX = "fr.peher.zikpr.widget.ACTION_SHUFFLE_MIX"
        const val ACTION_TOGGLE_AUTO_DJ = "fr.peher.zikpr.widget.ACTION_TOGGLE_AUTO_DJ"

        private val SUPPORTED_ACTIONS = setOf(
            ACTION_PREV,
            ACTION_PLAY_PAUSE,
            ACTION_NEXT,
            ACTION_TOGGLE_STAR,
            ACTION_PLAY_SIMILAR,
            ACTION_SHUFFLE_MIX,
            ACTION_TOGGLE_AUTO_DJ
        )

        private const val PREFS_NAME = "zikpr_widget_prefs"
        private const val KEY_TITLE = "last_title"
        private const val KEY_ARTIST = "last_artist"
        private const val KEY_ALBUM = "last_album"
        private const val KEY_PATH = "last_path"
        private const val KEY_QUEUE_LABEL = "queue_label"
        private const val KEY_IS_PLAYING = "is_playing"
        private const val KEY_IS_STARRED = "is_starred"
        private const val KEY_AUTO_DJ = "auto_dj"
        private const val KEY_POSITION_MS = "position_ms"
        private const val KEY_DURATION_MS = "duration_ms"
        private const val COVER_FILE_NAME = "widget_cover.png"
        private const val COVER_MAX_PX = 320

        @Volatile
        private var cachedCoverPath: String? = null

        @Volatile
        private var cachedCoverBitmap: Bitmap? = null

        private val coverLock = Any()

        fun hasWidgets(context: Context): Boolean {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ZikprPlayerWidgetProvider::class.java))
            return ids.isNotEmpty()
        }

        fun formatWidgetTime(ms: Long): String {
            val totalSec = (ms.coerceAtLeast(0L) / 1000L)
            val hours = totalSec / 3600L
            val minutes = (totalSec % 3600L) / 60L
            val seconds = totalSec % 60L
            return if (hours > 0L) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%d:%02d".format(minutes, seconds)
            }
        }

        fun computeProgressPermille(positionMs: Long, durationMs: Long): Int {
            if (durationMs <= 0L) return 0
            return ((positionMs.coerceIn(0L, durationMs) * 1000L) / durationMs).toInt().coerceIn(0, 1000)
        }

        fun updateWidgetState(
            context: Context,
            trackPath: String?,
            title: String?,
            artist: String?,
            album: String? = null,
            queueLabel: String? = null,
            isPlaying: Boolean,
            isStarred: Boolean? = null,
            autoDjEnabled: Boolean? = null,
            positionMs: Long? = null,
            durationMs: Long? = null,
            coverBitmap: Bitmap? = null,
            keepExistingCover: Boolean = false
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val safePath = trackPath ?: ""
            val safeTitle = title.orEmpty()
            val safeArtist = artist.orEmpty()
            val safeAlbum = album ?: prefs.getString(KEY_ALBUM, "").orEmpty()
            val safeQueueLabel = queueLabel ?: prefs.getString(KEY_QUEUE_LABEL, "").orEmpty()
            val safeStarred = isStarred ?: prefs.getBoolean(KEY_IS_STARRED, false)
            val safeAutoDj = autoDjEnabled ?: prefs.getBoolean(KEY_AUTO_DJ, true)
            val safePos = (positionMs ?: prefs.getLong(KEY_POSITION_MS, 0L)).coerceAtLeast(0L)
            val safeDur = (durationMs ?: prefs.getLong(KEY_DURATION_MS, 0L)).coerceAtLeast(0L)

            prefs.edit {
                putString(KEY_PATH, safePath)
                putString(KEY_TITLE, safeTitle)
                putString(KEY_ARTIST, safeArtist)
                putString(KEY_ALBUM, safeAlbum)
                putString(KEY_QUEUE_LABEL, safeQueueLabel)
                putBoolean(KEY_IS_PLAYING, isPlaying)
                putBoolean(KEY_IS_STARRED, safeStarred)
                putBoolean(KEY_AUTO_DJ, safeAutoDj)
                putLong(KEY_POSITION_MS, safePos)
                putLong(KEY_DURATION_MS, safeDur)
            }

            val finalBitmap = synchronized(coverLock) {
                when {
                    coverBitmap != null -> {
                        val processed = prepareRoundedSquareCover(coverBitmap, maxPx = COVER_MAX_PX)
                        cachedCoverPath = safePath
                        cachedCoverBitmap = processed
                        saveCoverToDisk(context, processed)
                        processed
                    }
                    keepExistingCover && safePath.isNotBlank() -> {
                        if (safePath == cachedCoverPath && cachedCoverBitmap != null) {
                            cachedCoverBitmap
                        } else {
                            loadCachedCover(context, safePath)
                        }
                    }
                    else -> {
                        if (safePath != cachedCoverPath) {
                            cachedCoverPath = safePath.ifBlank { null }
                            cachedCoverBitmap = null
                            if (safePath.isBlank()) deleteCoverFromDisk(context)
                        }
                        null
                    }
                }
            }

            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ZikprPlayerWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val snapshot = WidgetSnapshot(
                path = safePath,
                title = safeTitle,
                artist = safeArtist,
                album = safeAlbum,
                queueLabel = safeQueueLabel,
                isPlaying = isPlaying,
                isStarred = safeStarred,
                autoDjEnabled = safeAutoDj,
                positionMs = safePos,
                durationMs = safeDur
            )
            for (id in ids) {
                val mode = resolveLayoutMode(mgr.getAppWidgetOptions(id))
                mgr.updateAppWidget(id, buildRemoteViews(context, mode, snapshot, finalBitmap))
            }
        }

        fun updatePlayStateOnly(
            context: Context,
            isPlaying: Boolean,
            positionMs: Long? = null,
            durationMs: Long? = null
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val safePos = (positionMs ?: prefs.getLong(KEY_POSITION_MS, 0L)).coerceAtLeast(0L)
            val safeDur = (durationMs ?: prefs.getLong(KEY_DURATION_MS, 0L)).coerceAtLeast(0L)
            prefs.edit {
                putBoolean(KEY_IS_PLAYING, isPlaying)
                putLong(KEY_POSITION_MS, safePos)
                putLong(KEY_DURATION_MS, safeDur)
            }
            pushPartialProgress(context, isPlaying, safePos, safeDur, prefs.getString(KEY_QUEUE_LABEL, "").orEmpty())
        }

        fun updateProgressOnly(
            context: Context,
            positionMs: Long,
            durationMs: Long,
            isPlaying: Boolean
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val safePos = positionMs.coerceAtLeast(0L)
            val safeDur = durationMs.coerceAtLeast(0L)
            prefs.edit {
                putBoolean(KEY_IS_PLAYING, isPlaying)
                putLong(KEY_POSITION_MS, safePos)
                putLong(KEY_DURATION_MS, safeDur)
            }
            pushPartialProgress(context, isPlaying, safePos, safeDur, prefs.getString(KEY_QUEUE_LABEL, "").orEmpty())
        }

        fun updateFlagsOnly(
            context: Context,
            isStarred: Boolean,
            autoDjEnabled: Boolean,
            queueLabel: String? = null
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val safeQueueLabel = queueLabel ?: prefs.getString(KEY_QUEUE_LABEL, "").orEmpty()
            prefs.edit {
                putBoolean(KEY_IS_STARRED, isStarred)
                putBoolean(KEY_AUTO_DJ, autoDjEnabled)
                putString(KEY_QUEUE_LABEL, safeQueueLabel)
            }
            val snapshot = readSnapshot(context)
            val cover = loadCachedCover(context, snapshot.path)
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ZikprPlayerWidgetProvider::class.java))
            for (id in ids) {
                val mode = resolveLayoutMode(mgr.getAppWidgetOptions(id))
                mgr.updateAppWidget(id, buildRemoteViews(context, mode, snapshot, cover))
            }
        }

        private fun pushPartialProgress(
            context: Context,
            isPlaying: Boolean,
            positionMs: Long,
            durationMs: Long,
            queueLabel: String
        ) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ZikprPlayerWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val permille = computeProgressPermille(positionMs, durationMs)
            val elapsedTxt = formatWidgetTime(positionMs)
            val totalTxt = formatWidgetTime(durationMs)
            val badgeTxt = buildBadgeText(queueLabel, isPlaying)

            for (id in ids) {
                val mode = resolveLayoutMode(mgr.getAppWidgetOptions(id))
                val partial = RemoteViews(context.packageName, mode.layoutRes)
                partial.setImageViewResource(
                    R.id.widget_btn_play_pause,
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow
                )
                if (mode != LayoutMode.COMPACT) {
                    partial.setProgressBar(R.id.widget_progress, 1000, permille, false)
                    partial.setTextViewText(R.id.widget_time_elapsed, elapsedTxt)
                    partial.setTextViewText(R.id.widget_time_total, totalTxt)
                }
                if (mode == LayoutMode.LARGE) {
                    partial.setTextViewText(R.id.widget_badge, badgeTxt)
                }
                mgr.partiallyUpdateAppWidget(id, partial)
            }
        }

        private fun resolveLayoutMode(options: Bundle?): LayoutMode {
            val minHeightDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 130) ?: 130
            return when {
                minHeightDp < 115 -> LayoutMode.COMPACT
                minHeightDp >= 205 -> LayoutMode.LARGE
                else -> LayoutMode.MEDIUM
            }
        }

        private fun readSnapshot(context: Context): WidgetSnapshot {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return WidgetSnapshot(
                path = prefs.getString(KEY_PATH, "").orEmpty(),
                title = prefs.getString(KEY_TITLE, "").orEmpty(),
                artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
                album = prefs.getString(KEY_ALBUM, "").orEmpty(),
                queueLabel = prefs.getString(KEY_QUEUE_LABEL, "").orEmpty(),
                isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
                isStarred = prefs.getBoolean(KEY_IS_STARRED, false),
                autoDjEnabled = prefs.getBoolean(KEY_AUTO_DJ, true),
                positionMs = prefs.getLong(KEY_POSITION_MS, 0L).coerceAtLeast(0L),
                durationMs = prefs.getLong(KEY_DURATION_MS, 0L).coerceAtLeast(0L)
            )
        }

        private fun buildBadgeText(queueLabel: String, isPlaying: Boolean): String {
            val clean = queueLabel.trim()
            return when {
                clean.isNotEmpty() && isPlaying -> "zikPR • $clean"
                clean.isNotEmpty() -> "$clean • En pause"
                isPlaying -> "zikPR • En lecture"
                else -> "zikPR"
            }
        }

        private fun buildRemoteViews(
            context: Context,
            mode: LayoutMode,
            snapshot: WidgetSnapshot,
            coverBitmap: Bitmap?
        ): RemoteViews {
            val views = RemoteViews(context.packageName, mode.layoutRes)
            val titleText = snapshot.title.ifBlank { context.getString(R.string.app_name) }
            val subtitleText = when {
                snapshot.title.isBlank() -> context.getString(R.string.widget_idle_subtitle)
                mode == LayoutMode.MEDIUM && snapshot.album.isNotBlank() && snapshot.artist.isNotBlank() ->
                    "${snapshot.artist} — ${snapshot.album}"
                else -> snapshot.artist.ifBlank { context.getString(R.string.widget_idle_subtitle) }
            }

            views.setTextViewText(R.id.widget_title, titleText)
            views.setTextViewText(R.id.widget_artist, subtitleText)
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (snapshot.isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow
            )
            views.setImageViewResource(
                R.id.widget_btn_star,
                if (snapshot.isStarred) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
            )

            if (coverBitmap != null) {
                views.setImageViewBitmap(R.id.widget_cover, coverBitmap)
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_zikpr_music)
            }

            if (mode != LayoutMode.COMPACT) {
                views.setProgressBar(
                    R.id.widget_progress,
                    1000,
                    computeProgressPermille(snapshot.positionMs, snapshot.durationMs),
                    false
                )
                views.setTextViewText(R.id.widget_time_elapsed, formatWidgetTime(snapshot.positionMs))
                views.setTextViewText(R.id.widget_time_total, formatWidgetTime(snapshot.durationMs))
                views.setOnClickPendingIntent(
                    R.id.widget_btn_shuffle,
                    actionPendingIntent(context, ACTION_SHUFFLE_MIX, 16)
                )
            }

            if (mode == LayoutMode.LARGE) {
                views.setTextViewText(R.id.widget_badge, buildBadgeText(snapshot.queueLabel, snapshot.isPlaying))
                views.setTextViewText(R.id.widget_album, snapshot.album)
                views.setImageViewResource(
                    R.id.widget_btn_auto_dj,
                    if (snapshot.autoDjEnabled) R.drawable.ic_infinity_on else R.drawable.ic_infinity_off
                )
                views.setOnClickPendingIntent(
                    R.id.widget_btn_auto_dj,
                    actionPendingIntent(context, ACTION_TOGGLE_AUTO_DJ, 17)
                )
            }

            val launchIntent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val launchPending = PendingIntent.getActivity(
                context,
                10,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_cover, launchPending)
            views.setOnClickPendingIntent(R.id.widget_info, launchPending)

            views.setOnClickPendingIntent(R.id.widget_btn_prev, actionPendingIntent(context, ACTION_PREV, 11))
            views.setOnClickPendingIntent(R.id.widget_btn_play_pause, actionPendingIntent(context, ACTION_PLAY_PAUSE, 12))
            views.setOnClickPendingIntent(R.id.widget_btn_next, actionPendingIntent(context, ACTION_NEXT, 13))
            views.setOnClickPendingIntent(R.id.widget_btn_star, actionPendingIntent(context, ACTION_TOGGLE_STAR, 14))
            views.setOnClickPendingIntent(R.id.widget_btn_similar, actionPendingIntent(context, ACTION_PLAY_SIMILAR, 15))

            return views
        }

        private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, ZikprPlayerWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        private fun coverFile(context: Context): File = File(context.filesDir, COVER_FILE_NAME)

        private fun saveCoverToDisk(context: Context, bitmap: Bitmap) {
            runCatching {
                val target = coverFile(context)
                val tmp = File(context.filesDir, "$COVER_FILE_NAME.tmp")
                FileOutputStream(tmp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
                }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    tmp.renameTo(target)
                }
            }
        }

        private fun deleteCoverFromDisk(context: Context) {
            runCatching { coverFile(context).delete() }
        }

        private fun loadCachedCover(context: Context, trackPath: String): Bitmap? {
            if (trackPath.isBlank()) return null
            synchronized(coverLock) {
                if (trackPath == cachedCoverPath && cachedCoverBitmap != null) {
                    return cachedCoverBitmap
                }
                val file = coverFile(context)
                if (!file.exists()) return null
                val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                if (decoded != null) {
                    cachedCoverPath = trackPath
                    cachedCoverBitmap = decoded
                }
                return decoded
            }
        }

        private fun prepareRoundedSquareCover(src: Bitmap, maxPx: Int): Bitmap {
            val side = minOf(src.width, src.height).coerceAtLeast(1)
            val left = (src.width - side) / 2
            val top = (src.height - side) / 2
            val cropped = if (src.width == src.height) src else Bitmap.createBitmap(src, left, top, side, side)
            val targetSize = minOf(side, maxPx).coerceAtLeast(1)
            val scaled = if (cropped.width == targetSize) {
                cropped
            } else {
                Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
            }
            val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val radius = targetSize * 0.13f
            canvas.drawRoundRect(RectF(0f, 0f, targetSize.toFloat(), targetSize.toFloat()), radius, radius, paint)
            return output
        }
    }
}
