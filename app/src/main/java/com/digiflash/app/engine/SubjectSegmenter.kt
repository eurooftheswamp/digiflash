package com.digiflash.app.engine

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class SegmentationResult(
    val mask: FloatArray?,
    val width: Int,
    val height: Int,
    val foundSubject: Boolean,
    val elapsedMs: Long,
    val error: String? = null,
)

/**
 * Offline bundled ML Kit Selfie Segmentation wrapper.
 * Runs completely on-device with zero network access; gracefully returns null mask
 * if no person is present or if segmentation times out so the radial flash falloff takes over.
 */
object SubjectSegmenter {

    private val options = SelfieSegmenterOptions.Builder()
        .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
        .build()

    @Volatile
    private var segmenter: Segmenter? = null

    private fun getOrCreate(): Segmenter {
        return segmenter ?: synchronized(this) {
            segmenter ?: Segmentation.getClient(options).also { segmenter = it }
        }
    }

    suspend fun segment(bitmap: Bitmap, timeoutMs: Long = 10_000L): SegmentationResult =
        withContext(Dispatchers.Default) {
            val start = System.currentTimeMillis()
            try {
                val raw = withTimeoutOrNull(timeoutMs) {
                    val input = InputImage.fromBitmap(bitmap, 0)
                    suspendCancellableCoroutine { cont ->
                        getOrCreate().process(input)
                            .addOnSuccessListener { result ->
                                if (cont.isActive) cont.resume(result)
                            }
                            .addOnFailureListener { err ->
                                if (cont.isActive) cont.resumeWithException(err)
                            }
                    }
                }
                val elapsed = System.currentTimeMillis() - start
                if (raw == null) {
                    return@withContext SegmentationResult(
                        mask = null,
                        width = bitmap.width,
                        height = bitmap.height,
                        foundSubject = false,
                        elapsedMs = elapsed,
                        error = "Segmentation timed out after ${timeoutMs}ms (using radial flash falloff)",
                    )
                }

                val mw = raw.width
                val mh = raw.height
                val buf = raw.buffer
                buf.rewind()
                val rawFloats = FloatArray(mw * mh)
                for (i in rawFloats.indices) {
                    rawFloats[i] = buf.float.coerceIn(0f, 1f)
                }

                val hasSubject = G7XPixelProcessor.hasMeaningfulSubject(rawFloats)
                if (!hasSubject) {
                    return@withContext SegmentationResult(
                        mask = null,
                        width = bitmap.width,
                        height = bitmap.height,
                        foundSubject = false,
                        elapsedMs = elapsed,
                    )
                }

                val scaled = if (mw == bitmap.width && mh == bitmap.height) {
                    rawFloats
                } else {
                    val feather = ((minOf(bitmap.width, bitmap.height) / 180).coerceIn(2, 8))
                    G7XPixelProcessor.upscaleAndFeatherMask(
                        srcMask = rawFloats,
                        srcW = mw,
                        srcH = mh,
                        dstW = bitmap.width,
                        dstH = bitmap.height,
                        featherRadius = feather,
                    )
                }

                SegmentationResult(
                    mask = scaled,
                    width = bitmap.width,
                    height = bitmap.height,
                    foundSubject = true,
                    elapsedMs = elapsed,
                )
            } catch (t: Throwable) {
                SegmentationResult(
                    mask = null,
                    width = bitmap.width,
                    height = bitmap.height,
                    foundSubject = false,
                    elapsedMs = System.currentTimeMillis() - start,
                    error = t.message ?: t::class.java.simpleName,
                )
            }
        }
}
