package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

/**
 * Lite mode for weak internet in remote valleys:
 *  - photos in the feed load only when tapped
 *  - reels don't start playing by themselves
 *  - photos are shrunk and videos converted to 480p before upload
 *  - posts made without signal wait in an outbox and go out when signal returns
 */
object LiteMode {
    private const val PREFS = "yarkhoon_lite_mode"
    private const val KEY_ENABLED = "lite_enabled"
    private const val KEY_ASKED = "lite_auto_suggested"

    private var prefs: SharedPreferences? = null
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _enabled.value = prefs?.getBoolean(KEY_ENABLED, false) ?: false
    }

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.putBoolean(KEY_ASKED, true)?.apply()
    }

    val isEnabled: Boolean get() = _enabled.value
}

/** Tracks whether the phone currently has a working internet connection. */
object NetworkMonitor {
    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
    private var registered = false

    fun start(context: Context) {
        if (registered) return
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        _isOnline.value = currentlyOnline(cm)
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _isOnline.value = true
                }

                override fun onLost(network: Network) {
                    _isOnline.value = currentlyOnline(cm)
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    _isOnline.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                }
            })
            registered = true
        } catch (e: Exception) {
            Log.w("NetworkMonitor", "Could not watch the network: ${e.message}")
        }
    }

    private fun currentlyOnline(cm: ConnectivityManager): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

/** A post saved on the phone while there was no signal. */
data class QueuedPost(
    val id: String,
    val text: String,
    val type: PostType,
    val localMediaPath: String?,
    val tags: List<String>,
    val location: String?,
    val voiceDurationSec: Int,
    val language: String?,
    val queuedAt: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("text", text)
        put("type", type.name)
        put("localMediaPath", localMediaPath ?: "")
        put("tags", JSONArray(tags))
        put("location", location ?: "")
        put("voiceDurationSec", voiceDurationSec)
        put("language", language ?: "")
        put("queuedAt", queuedAt)
    }

    companion object {
        fun fromJson(o: JSONObject): QueuedPost? = try {
            val tagsArr = o.optJSONArray("tags") ?: JSONArray()
            QueuedPost(
                id = o.getString("id"),
                text = o.optString("text", ""),
                type = runCatching { PostType.valueOf(o.optString("type", "TEXT")) }.getOrDefault(PostType.TEXT),
                localMediaPath = o.optString("localMediaPath", "").ifBlank { null },
                tags = (0 until tagsArr.length()).map { tagsArr.getString(it) },
                location = o.optString("location", "").ifBlank { null },
                voiceDurationSec = o.optInt("voiceDurationSec", 0),
                language = o.optString("language", "").ifBlank { null },
                queuedAt = o.optLong("queuedAt", 0L)
            )
        } catch (_: Exception) {
            null
        }

        fun listToJson(items: List<QueuedPost>): String = JSONArray().apply { items.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(json: String?): List<QueuedPost> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

/** Posts waiting for signal. Media is copied into the app's own storage so it survives a restart. */
object OfflinePostOutbox {
    private const val PREFS = "yarkhoon_outbox"
    private const val KEY_ITEMS = "items"
    const val MAX_ITEMS = 20

    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun load(context: Context): List<QueuedPost> {
        val items = QueuedPost.listFromJson(prefs(context).getString(KEY_ITEMS, null))
        _count.value = items.size
        return items
    }

    @Synchronized
    private fun save(context: Context, items: List<QueuedPost>) {
        prefs(context).edit().putString(KEY_ITEMS, QueuedPost.listToJson(items)).apply()
        _count.value = items.size
    }

    /** Copies the media into app storage and adds the post to the outbox. */
    fun enqueue(
        context: Context,
        text: String,
        type: PostType,
        mediaUri: String?,
        tags: List<String>,
        location: String?,
        voiceDurationSec: Int,
        language: String?
    ): Result<QueuedPost> = runCatching {
        val current = load(context)
        require(current.size < MAX_ITEMS) { "Your outbox is full. Please wait for signal to send the earlier posts." }
        val id = "post_${System.currentTimeMillis()}"
        val localPath = mediaUri?.takeIf { it.isNotBlank() }?.let { copyToOutbox(context, it, id, type) }
        val item = QueuedPost(id, text, type, localPath, tags, location, voiceDurationSec, language, System.currentTimeMillis())
        save(context, current + item)
        item
    }

    fun remove(context: Context, id: String) {
        val current = load(context)
        current.firstOrNull { it.id == id }?.localMediaPath?.let { runCatching { File(it).delete() } }
        save(context, current.filterNot { it.id == id })
    }

    private fun copyToOutbox(context: Context, uriString: String, id: String, type: PostType): String {
        val dir = File(context.filesDir, "outbox").apply { mkdirs() }
        val ext = if (type == PostType.VIDEO || type == PostType.REEL || type == PostType.VOICE) "mp4" else "jpg"
        val out = File(dir, "$id.$ext")
        val uri = Uri.parse(uriString)
        val input = if (uri.scheme == "file" || uri.scheme == null) {
            File(uri.path ?: uriString).inputStream()
        } else {
            context.contentResolver.openInputStream(uri) ?: error("Could not read the selected file.")
        }
        input.use { src -> FileOutputStream(out).use { dst -> src.copyTo(dst) } }
        return out.absolutePath
    }
}

/** Shrinks photos and converts videos to 480p before upload, to save data. */
object MediaCompressor {
    /** Longest side of a photo in Lite mode, and its JPEG quality. */
    const val LITE_MAX_SIDE = 1280
    const val LITE_JPEG_QUALITY = 65

    /** Sample size so the decoded photo is at least [maxSide] on its longest side, but not much larger. */
    fun sampleSizeFor(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        val longest = maxOf(width, height)
        while (longest / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    /** Target size keeping aspect ratio, never upscaling. */
    fun targetSize(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= maxSide || longest <= 0) return width to height
        val scale = maxSide.toFloat() / longest
        return Math.round(width * scale).coerceAtLeast(1) to Math.round(height * scale).coerceAtLeast(1)
    }

    /** Returns a new, smaller JPEG file, or null when the photo can't be read (the original is then uploaded). */
    fun compressPhoto(context: Context, source: File, maxSide: Int = LITE_MAX_SIDE, quality: Int = LITE_JPEG_QUALITY): File? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else {
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxSide) }
            val decoded = BitmapFactory.decodeFile(source.absolutePath, opts)
            if (decoded == null) {
                null
            } else {
                val (w, h) = targetSize(decoded.width, decoded.height, maxSide)
                var bitmap = if (w != decoded.width || h != decoded.height) Bitmap.createScaledBitmap(decoded, w, h, true) else decoded
                val rotation = when (ExifInterface(source.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
                if (rotation != 0f) {
                    bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation) }, true)
                }
                val out = File(context.cacheDir, "lite_${System.currentTimeMillis()}.jpg")
                FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
                if (out.length() in 1 until source.length()) out else { out.delete(); null }
            }
        }
    } catch (e: Exception) {
        Log.w("MediaCompressor", "Photo compression skipped: ${e.message}")
        null
    }

    /** Converts a video to 480p H.264. Returns null on failure (the original is then uploaded). */
    suspend fun compressVideo(context: Context, source: File): File? = withContext(Dispatchers.Main) {
        val out = File(context.cacheDir, "lite_${System.currentTimeMillis()}.mp4")
        try {
            suspendCancellableCoroutine { cont ->
                val transformer = Transformer.Builder(context.applicationContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(if (out.length() in 1 until source.length()) out else null)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            Log.w("MediaCompressor", "Video compression failed: ${exportException.message}")
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                    .build()
                val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
                    .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(480))))
                    .build()
                transformer.start(item, out.absolutePath)
                cont.invokeOnCancellation { runCatching { transformer.cancel() } }
            }
        } catch (e: Exception) {
            Log.w("MediaCompressor", "Video compression skipped: ${e.message}")
            null
        }
    }
}
