package com.digiflash.app.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Calendar
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * EXIF-aware photo loading, G7X direct-flash rendering, digicam date stamp drawing,
 * and MediaStore gallery export (Pictures/DigiFlash).
 */
object PhotoRenderer {

    /**
     * Load a bitmap from [uri] with proper EXIF rotation applied (essential for S25 Ultra portrait shots).
     * If [maxLongEdge] > 0, subsamples and scales so the longest edge does not exceed [maxLongEdge].
     */
    suspend fun loadBitmapWithExif(
        context: Context,
        uri: Uri,
        maxLongEdge: Int = 0,
    ): Bitmap = withContext(Dispatchers.IO) {
        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            try {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: throw IOException("Could not open image stream")

        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) throw IOException("Invalid image dimensions")

        var inSampleSize = 1
        if (maxLongEdge > 0) {
            val longest = max(rawW, rawH)
            while (longest / (inSampleSize * 2) >= maxLongEdge) {
                inSampleSize *= 2
            }
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            this.inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: throw IOException("Failed to decode image")

        val oriented = applyExifOrientation(decoded, orientation)
        if (oriented !== decoded) decoded.recycle()

        if (maxLongEdge > 0) {
            val longest = max(oriented.width, oriented.height)
            if (longest > maxLongEdge) {
                val scale = maxLongEdge.toFloat() / longest.toFloat()
                val targetW = max(1, (oriented.width * scale).roundToInt())
                val targetH = max(1, (oriented.height * scale).roundToInt())
                val scaled = Bitmap.createScaledBitmap(oriented, targetW, targetH, true)
                if (scaled !== oriented) oriented.recycle()
                return@withContext scaled
            }
        }
        oriented
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Render a processed Bitmap using [G7XPixelProcessor] and optional classic digicam date stamp.
     */
    suspend fun renderBitmap(
        source: Bitmap,
        params: FlashParams,
        subjectMask: FloatArray? = null,
    ): Bitmap = withContext(Dispatchers.Default) {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)

        val maskForSize = if (subjectMask != null && subjectMask.size == w * h) {
            subjectMask
        } else null

        val outPixels = G7XPixelProcessor.processPixels(
            srcPixels = srcPixels,
            width = w,
            height = h,
            params = params,
            subjectMask = maskForSize,
        )

        val outBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(outPixels, 0, w, 0, 0, w, h)

        if (params.dateStamp) {
            drawDateStamp(outBitmap)
        }
        outBitmap
    }

    fun drawDateStamp(bitmap: Bitmap, calendar: Calendar = Calendar.getInstance()) {
        val stamp = G7XPixelProcessor.formatDateStamp(
            year = calendar.get(Calendar.YEAR),
            month = calendar.get(Calendar.MONTH) + 1,
            day = calendar.get(Calendar.DAY_OF_MONTH),
        )
        val canvas = Canvas(bitmap)
        val textSize = (minOf(bitmap.width, bitmap.height) * 0.044f).coerceIn(18f, 160f)
        val marginX = bitmap.width * 0.045f
        val marginY = bitmap.height * 0.045f

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            this.textSize = textSize
            color = Color.argb(190, 20, 8, 0)
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.08f
            style = Paint.Style.STROKE
            strokeWidth = (textSize * 0.09f).coerceAtLeast(2f)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            this.textSize = textSize
            color = Color.rgb(255, 146, 36) // Classic amber-orange digicam LCD stamp
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.08f
            style = Paint.Style.FILL
        }

        val x = bitmap.width - marginX
        val y = bitmap.height - marginY
        canvas.drawText(stamp, x, y, shadowPaint)
        canvas.drawText(stamp, x, y, fillPaint)
    }

    /**
     * Save [bitmap] as a high-quality JPEG into Pictures/DigiFlash via MediaStore.
     */
    suspend fun saveToGallery(context: Context, bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        val fileName = "DigiFlash_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DigiFlash")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore failed to create image entry")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                    throw IOException("JPEG compression failed")
                }
            } ?: throw IOException("Could not open MediaStore output stream")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
            uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }
}
