package fr.peher.zikpr.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import fr.peher.zikpr.BuildConfig
import fr.peher.zikpr.R
import fr.peher.zikpr.ZikprApp
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

class ZikprArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String =
        when (uri.pathSegments.firstOrNull()) {
            "icon" -> "image/png"
            else -> "image/jpeg"
        }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("Context unavailable")
        val file = resolveArtworkFile(ctx, uri)
            ?: throw FileNotFoundException("Artwork not found for $uri")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    companion object {
        const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.artwork"

        private val ICON_MAP = mapOf(
            "ic_zikpr_music" to R.drawable.zikpr_logo,
            "ic_shuffle_mix" to R.drawable.ic_shuffle_mix,
            "ic_album_disc" to R.drawable.ic_album_disc,
            "ic_artist_person" to R.drawable.ic_artist_person,
            "ic_playlist_queue" to R.drawable.ic_playlist_queue,
            "ic_library_folder" to R.drawable.ic_library_folder,
            "ic_heart_filled" to R.drawable.ic_heart_filled
        )

        private val recentMissesMs = ConcurrentHashMap<String, Long>()
        private const val MISS_COOLDOWN_MS = 15_000L

        fun coverUri(coverOrTrackPath: String, size: Int = 360): Uri {
            if (coverOrTrackPath.isBlank()) return iconUri("ic_album_disc")
            return Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("cover")
                .appendQueryParameter("p", MediaIds.encodeB64(coverOrTrackPath))
                .appendQueryParameter("sz", size.coerceIn(128, 600).toString())
                .build()
        }

        fun iconUri(iconName: String): Uri =
            Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("icon")
                .appendPath(iconName)
                .build()

        fun resolveArtworkFile(context: Context, uri: Uri): File? {
            val cacheDir = File(context.cacheDir, "aa_art_cache").apply { mkdirs() }
            val segs = uri.pathSegments

            if (segs.firstOrNull() == "icon") {
                val name = segs.getOrNull(1) ?: "ic_zikpr_music"
                return ensureIconPng(context, cacheDir, name)
            }

            val encodedPath = uri.getQueryParameter("p").orEmpty()
            val sz = uri.getQueryParameter("sz")?.toIntOrNull()?.coerceIn(128, 600) ?: 360
            val trackOrCoverPath = runCatching { MediaIds.decodeB64(encodedPath) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: return ensureIconPng(context, cacheDir, "ic_zikpr_music")

            val app = context.applicationContext as? ZikprApp
            val container = app?.container
            if (container != null) {
                container.offlineCache.localCoverFileOrNull(trackOrCoverPath)?.let { return it }
            }

            val cacheFile = File(cacheDir, "${sha256(trackOrCoverPath)}_$sz.jpg")
            if (cacheFile.exists() && cacheFile.length() > 0L) {
                return cacheFile
            }

            val cacheKey = "${trackOrCoverPath}_$sz"
            val lastMiss = recentMissesMs[cacheKey]
            val now = System.currentTimeMillis()
            if (container != null && container.sessionStore.current.isLoggedIn &&
                (lastMiss == null || now - lastMiss > MISS_COOLDOWN_MS)
            ) {
                val remoteUrl = container.api.coverUrl(trackOrCoverPath, size = sz)
                if (remoteUrl != null) {
                    val downloaded = runCatching {
                        val req = Request.Builder().url(remoteUrl).get().build()
                        container.api.okHttpClient.newCall(req).execute().use { res ->
                            if (!res.isSuccessful) return@use null
                            val bytes = res.body?.bytes() ?: return@use null
                            if (bytes.isEmpty()) return@use null
                            val tmp = File.createTempFile("cov_", ".tmp", cacheDir)
                            FileOutputStream(tmp).use { it.write(bytes) }
                            if (!tmp.renameTo(cacheFile)) {
                                tmp.copyTo(cacheFile, overwrite = true)
                                tmp.delete()
                            }
                            cacheFile
                        }
                    }.getOrNull()
                    if (downloaded != null && downloaded.exists() && downloaded.length() > 0L) {
                        recentMissesMs.remove(cacheKey)
                        return downloaded
                    }
                }
                recentMissesMs[cacheKey] = now
            }

            return ensureIconPng(context, cacheDir, "ic_zikpr_music")
        }

        fun renderIconBitmap(context: Context, iconResId: Int): Bitmap {
            val size = 256
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val drawable = ContextCompat.getDrawable(context, iconResId)
            if (iconResId == R.drawable.zikpr_logo) {
                drawable?.setBounds(0, 0, size, size)
                drawable?.draw(canvas)
                return bmp
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#161B22")
            }
            canvas.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 48f, 48f, paint)
            if (drawable != null) {
                val pad = (size * 0.24f).toInt()
                drawable.setBounds(pad, pad, size - pad, size - pad)
                drawable.draw(canvas)
            }
            return bmp
        }

        fun ensureIconPng(context: Context, cacheDir: File, iconName: String): File {
            val safeName = if (ICON_MAP.containsKey(iconName)) iconName else "ic_zikpr_music"
            val file = File(cacheDir, "icon_v2_$safeName.png")
            if (file.exists() && file.length() > 0L) return file

            val resId = ICON_MAP[safeName] ?: R.drawable.zikpr_logo
            val bmp = renderIconBitmap(context, resId)
            val tmp = File.createTempFile("ico_", ".tmp", cacheDir)
            FileOutputStream(tmp).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            return file
        }

        fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int = 600): Bitmap? {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while ((opts.outWidth / sample) > maxDim * 2 || (opts.outHeight / sample) > maxDim * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
            return scaleDown(bmp, maxDim)
        }

        fun decodeSampledFile(file: File, maxDim: Int = 600): Bitmap? {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while ((opts.outWidth / sample) > maxDim * 2 || (opts.outHeight / sample) > maxDim * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
            return scaleDown(bmp, maxDim)
        }

        fun scaleDown(bmp: Bitmap, maxDim: Int = 600): Bitmap {
            val w = bmp.width
            val h = bmp.height
            if (w <= maxDim && h <= maxDim) return bmp
            val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
            val nw = (w * ratio).toInt().coerceAtLeast(1)
            val nh = (h * ratio).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(bmp, nw, nh, true)
        }

        private fun sha256(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
