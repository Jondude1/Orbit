package com.jondude1.orbit.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Photos live as JPEG files in the app's own storage (files/media), next to
 * the database that lists them. Big camera images are scaled down on the way
 * in so a few hundred photos don't fill the phone.
 */
object PhotoStore {
    private const val TAG = "PhotoStore"
    const val MAX_EDGE = 2560
    private const val ORPHAN_GRACE_MS = 24L * 60 * 60 * 1000

    private lateinit var dir: File
    private lateinit var captureDir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        dir = File(context.filesDir, "media").apply { mkdirs() }
        captureDir = File(context.cacheDir, "capture").apply { mkdirs() }
    }

    fun file(m: Media): File = File(dir, m.fileName)

    /** A fresh file the camera app can write into, shared through Orbit's FileProvider. */
    fun newCaptureTarget(context: Context): Pair<File, Uri> {
        captureDir.mkdirs()
        val f = File(captureDir, "capture-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", f)
        return f to uri
    }

    /** Copies a picked or captured image into Orbit, upright and scaled down. */
    suspend fun importImage(context: Context, uri: Uri): Media = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw IOException("Couldn't open that image")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("That file isn't an image Orbit can read")

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_EDGE)
        }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IOException("Couldn't read that image")
        val rotation = resolver.openInputStream(uri)?.use { exifRotation(ExifInterface(it)) } ?: 0
        val upright = scaleAndRotate(decoded, MAX_EDGE, rotation)

        val m = Media(fileName = "${newId()}.jpg", width = upright.width, height = upright.height, createdAt = System.currentTimeMillis())
        File(dir, m.fileName).outputStream().use { out ->
            if (!upright.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw IOException("Couldn't save the photo")
        }
        if (upright !== decoded) upright.recycle()
        decoded.recycle()
        m
    }

    /** Saves a drawn picture (a sketch) the same way as a photo. */
    suspend fun saveBitmap(b: Bitmap): Media = withContext(Dispatchers.IO) {
        val m = Media(fileName = "${newId()}.jpg", width = b.width, height = b.height, createdAt = System.currentTimeMillis())
        File(dir, m.fileName).outputStream().use { out ->
            if (!b.compress(Bitmap.CompressFormat.JPEG, 92, out)) throw IOException("Couldn't save the sketch")
        }
        m
    }

    /**
     * Smaller JPEG copies for AI to look at: at most [maxCount] pictures with
     * the long edge at [maxEdge], so a request stays small on a home network.
     */
    suspend fun forAi(photos: List<Media>, maxEdge: Int = 1280, maxCount: Int = 4): List<ByteArray> =
        withContext(Dispatchers.IO) {
            photos.takeLast(maxCount).mapNotNull { m ->
                val f = file(m)
                if (!f.exists()) return@mapNotNull null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, bounds)
                val opts = BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxEdge) }
                val bmp = BitmapFactory.decodeFile(f.path, opts) ?: return@mapNotNull null
                val small = scaleAndRotate(bmp, maxEdge, 0)
                val bytes = java.io.ByteArrayOutputStream().use { out ->
                    small.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    out.toByteArray()
                }
                if (small !== bmp) small.recycle()
                bmp.recycle()
                bytes
            }
        }

    /** Deletes photo files nothing points at any more, once they're a day old (so undo still works). */
    fun cleanUp(referenced: Set<String>, now: Long = System.currentTimeMillis()) {
        if (!::dir.isInitialized) return
        scope.launch {
            runCatching {
                dir.listFiles()?.forEach { f ->
                    if (f.name !in referenced && now - f.lastModified() > ORPHAN_GRACE_MS) f.delete()
                }
                captureDir.listFiles()?.forEach { f -> if (now - f.lastModified() > ORPHAN_GRACE_MS) f.delete() }
            }.onFailure { Log.w(TAG, "Photo clean-up skipped", it) }
        }
    }

    /** The largest power-of-two step down that still leaves the long edge at or above [maxEdge]. */
    fun sampleSizeFor(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        val longEdge = maxOf(width, height)
        while (longEdge / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }

    /** Width and height after fitting the long edge inside [maxEdge], keeping the shape. */
    fun fitWithin(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
        val longEdge = maxOf(width, height)
        if (longEdge <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longEdge
        return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
    }

    private fun exifRotation(exif: ExifInterface): Int =
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }

    private fun scaleAndRotate(src: Bitmap, maxEdge: Int, rotation: Int): Bitmap {
        val (w, h) = fitWithin(src.width, src.height, maxEdge)
        if (rotation == 0 && w == src.width && h == src.height) return src
        val m = Matrix().apply {
            postScale(w.toFloat() / src.width, h.toFloat() / src.height)
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }
}
