package com.digiflash.app.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Offline hardware-accelerated video exporter backed by AndroidX Media3 Transformer.
 * Preserves audio, orientation, and aspect ratio; reports live progress %; supports cancellation
 * and stall timeouts; writes final MP4 to Movies/DigiFlash via MediaStore.
 */
@UnstableApi
object VideoExporter {

    /**
     * Extract a preview frame from [uri] (with rotation already applied by MediaMetadataRetriever)
     * so the user can tune sliders and compare Before/After on a real video frame.
     */
    suspend fun extractPreviewFrame(
        context: Context,
        uri: Uri,
        maxLongEdge: Int = 1080,
    ): Bitmap = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val raw = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: throw IOException("Could not extract preview frame from video")
            val longest = max(raw.width, raw.height)
            if (maxLongEdge > 0 && longest > maxLongEdge) {
                val scale = maxLongEdge.toFloat() / longest.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    max(1, (raw.width * scale).roundToInt()),
                    max(1, (raw.height * scale).roundToInt()),
                    true,
                )
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Export [inputUri] with the G7X OpenGL shader applied and save to Movies/DigiFlash.
     * Caller can cancel the coroutine to abort export cleanly.
     */
    suspend fun exportVideo(
        context: Context,
        inputUri: Uri,
        params: FlashParams,
        onProgress: (Int) -> Unit,
        stallTimeoutMs: Long = 120_000L,
    ): Uri = withContext(Dispatchers.Main) {
        val tempOut = File(context.cacheDir, "digiflash_export_${System.currentTimeMillis()}.mp4")
        val done = CompletableDeferred<Unit>()
        val mainHandler = Handler(Looper.getMainLooper())

        val videoEffects = listOf<Effect>(G7XVideoEffect(params.clamped()))
        val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
            .setEffects(Effects(/* audioProcessors= */ emptyList(), videoEffects))
            .build()

        val transformer = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (!done.isCompleted) done.complete(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    if (!done.isCompleted) done.completeExceptionally(exportException)
                }
            })
            .build()

        val progressHolder = ProgressHolder()
        var lastProgress = -1
        var lastChangeAt = System.currentTimeMillis()

        val pollJob = launch {
            while (isActive && !done.isCompleted) {
                val state = transformer.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val pct = progressHolder.progress.coerceIn(0, 100)
                    if (pct != lastProgress) {
                        lastProgress = pct
                        lastChangeAt = System.currentTimeMillis()
                        onProgress(pct)
                    }
                }
                if (System.currentTimeMillis() - lastChangeAt > stallTimeoutMs) {
                    transformer.cancel()
                    done.completeExceptionally(
                        IOException("Video export stalled for ${stallTimeoutMs / 1000}s and was cancelled")
                    )
                    break
                }
                delay(200L)
            }
        }

        try {
            transformer.start(editedMediaItem, tempOut.absolutePath)
            done.await()
            onProgress(100)
            saveVideoToGallery(context, tempOut)
        } catch (ce: CancellationException) {
            mainHandler.post { try { transformer.cancel() } catch (_: Exception) {} }
            throw ce
        } finally {
            pollJob.cancel()
            tempOut.delete()
        }
    }

    private suspend fun saveVideoToGallery(context: Context, mp4File: File): Uri =
        withContext(Dispatchers.IO) {
            if (!mp4File.exists() || mp4File.length() == 0L) {
                throw IOException("Exported MP4 file is missing or empty")
            }
            val fileName = "DigiFlash_${System.currentTimeMillis()}.mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/DigiFlash")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("MediaStore failed to create video entry")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    mp4File.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IOException("Could not open MediaStore video output stream")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                }
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        }
}
