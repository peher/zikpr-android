package fr.peher.zikpr.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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

class ZikprPlayerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val title = prefs.getString(KEY_TITLE, "").orEmpty()
        val artist = prefs.getString(KEY_ARTIST, "").orEmpty()
        val path = prefs.getString(KEY_PATH, "").orEmpty()
        val isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
        val cover = if (path.isNotBlank() && path == cachedCoverPath) cachedCoverBitmap else null

        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context, title, artist, isPlaying, cover))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in setOf(ACTION_PREV, ACTION_PLAY_PAUSE, ACTION_NEXT)) return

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

                            else -> {
                                val cmdFuture = controller.sendCustomCommand(
                                    SessionCommand(ZikprMediaLibraryService.ACTION_WIDGET_RESUME_OR_MIX, Bundle.EMPTY),
                                    Bundle.EMPTY
                                )
                                cmdFuture.addListener({
                                    controller.release()
                                    pendingResult.finish()
                                }, mainExecutor)
                            }
                        }
                    }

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

    companion object {
        const val ACTION_PREV = "fr.peher.zikpr.widget.ACTION_PREV"
        const val ACTION_PLAY_PAUSE = "fr.peher.zikpr.widget.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "fr.peher.zikpr.widget.ACTION_NEXT"

        private const val PREFS_NAME = "zikpr_widget_prefs"
        private const val KEY_TITLE = "last_title"
        private const val KEY_ARTIST = "last_artist"
        private const val KEY_PATH = "last_path"
        private const val KEY_IS_PLAYING = "is_playing"

        @Volatile
        private var cachedCoverPath: String? = null

        @Volatile
        private var cachedCoverBitmap: Bitmap? = null

        fun updateWidgetState(
            context: Context,
            trackPath: String?,
            title: String?,
            artist: String?,
            isPlaying: Boolean,
            coverBitmap: Bitmap? = null,
            keepExistingCover: Boolean = false
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val safePath = trackPath ?: ""
            val safeTitle = title.orEmpty()
            val safeArtist = artist.orEmpty()

            prefs.edit {
                putString(KEY_PATH, safePath)
                putString(KEY_TITLE, safeTitle)
                putString(KEY_ARTIST, safeArtist)
                putBoolean(KEY_IS_PLAYING, isPlaying)
            }

            val finalBitmap = when {
                coverBitmap != null -> {
                    val scaled = scaleForWidget(coverBitmap, maxPx = 220)
                    cachedCoverPath = safePath
                    cachedCoverBitmap = scaled
                    scaled
                }
                keepExistingCover && safePath.isNotBlank() && safePath == cachedCoverPath -> cachedCoverBitmap
                else -> {
                    if (safePath != cachedCoverPath) {
                        cachedCoverPath = safePath.ifBlank { null }
                        cachedCoverBitmap = null
                    }
                    null
                }
            }

            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ZikprPlayerWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context, safeTitle, safeArtist, isPlaying, finalBitmap)
            mgr.updateAppWidget(ids, views)
        }

        fun updatePlayStateOnly(context: Context, isPlaying: Boolean) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val path = prefs.getString(KEY_PATH, "").orEmpty()
            val title = prefs.getString(KEY_TITLE, "").orEmpty()
            val artist = prefs.getString(KEY_ARTIST, "").orEmpty()
            updateWidgetState(
                context = context,
                trackPath = path,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                coverBitmap = null,
                keepExistingCover = true
            )
        }

        private fun buildRemoteViews(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            coverBitmap: Bitmap?
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_player)
            views.setTextViewText(R.id.widget_title, title.ifBlank { context.getString(R.string.app_name) })
            views.setTextViewText(
                R.id.widget_artist,
                artist.ifBlank { context.getString(R.string.widget_idle_subtitle) }
            )
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow
            )

            if (coverBitmap != null) {
                views.setImageViewBitmap(R.id.widget_cover, coverBitmap)
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_zikpr_music)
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

        private fun scaleForWidget(src: Bitmap, maxPx: Int): Bitmap {
            val w = src.width
            val h = src.height
            if (w <= maxPx && h <= maxPx) return src
            val ratio = maxPx.toFloat() / maxOf(w, h).toFloat()
            val nw = (w * ratio).toInt().coerceAtLeast(1)
            val nh = (h * ratio).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(src, nw, nh, true)
        }
    }
}
