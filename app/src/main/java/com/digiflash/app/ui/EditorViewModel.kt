package com.digiflash.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.digiflash.app.engine.FlashParams
import com.digiflash.app.engine.FlashPreset
import com.digiflash.app.engine.PhotoRenderer
import com.digiflash.app.engine.SubjectSegmenter
import com.digiflash.app.engine.VideoExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditorUiState(
    val mediaUri: Uri? = null,
    val isVideo: Boolean = false,
    val originalPreview: Bitmap? = null,
    val processedPreview: Bitmap? = null,
    val maskModeLabel: String = "",
    val activePreset: FlashPreset = FlashPreset.G7X_FLASH,
    val params: FlashParams = FlashPreset.G7X_FLASH.params,
    val showBeforeToggle: Boolean = false,
    val isLoadingMedia: Boolean = false,
    val isRenderingPreview: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Int = 0,
    val exportedUri: Uri? = null,
    val showExportedVideoPlayer: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@UnstableApi
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private var cachedPreviewMask: FloatArray? = null
    private var previewRenderJob: Job? = null
    private var exportJob: Job? = null

    fun loadMedia(uri: Uri, isVideo: Boolean) {
        exportJob?.cancel()
        previewRenderJob?.cancel()
        cachedPreviewMask = null

        _state.update {
            it.copy(
                mediaUri = uri,
                isVideo = isVideo,
                isLoadingMedia = true,
                exportedUri = null,
                showExportedVideoPlayer = false,
                showBeforeToggle = false,
                statusMessage = if (isVideo) "Extracting video frame..." else "Loading photo & running offline subject mask...",
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val previewBmp = if (isVideo) {
                    VideoExporter.extractPreviewFrame(ctx, uri, maxLongEdge = 1080)
                } else {
                    PhotoRenderer.loadBitmapWithExif(ctx, uri, maxLongEdge = 1080)
                }

                var maskLabel = "Radial flash falloff (video shader)"
                if (!isVideo) {
                    val seg = SubjectSegmenter.segment(previewBmp)
                    cachedPreviewMask = seg.mask
                    maskLabel = when {
                        seg.foundSubject -> "Subject mask + flash falloff (${seg.elapsedMs}ms)"
                        seg.error != null -> "Radial flash falloff (mask fallback)"
                        else -> "Radial flash falloff (no person detected)"
                    }
                }

                _state.update {
                    it.copy(
                        originalPreview = previewBmp,
                        maskModeLabel = maskLabel,
                        isLoadingMedia = false,
                        statusMessage = null,
                    )
                }
                schedulePreviewRender(debounceMs = 0L)
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isLoadingMedia = false,
                        statusMessage = null,
                        errorMessage = "Could not load media: ${t.message ?: t::class.java.simpleName}",
                    )
                }
            }
        }
    }

    fun selectPreset(preset: FlashPreset) {
        _state.update {
            it.copy(
                activePreset = preset,
                params = preset.params,
                showExportedVideoPlayer = false,
                errorMessage = null,
            )
        }
        schedulePreviewRender(debounceMs = 0L)
    }

    fun updateParams(transform: (FlashParams) -> FlashParams) {
        _state.update {
            it.copy(
                params = transform(it.params).clamped(),
                showExportedVideoPlayer = false,
                errorMessage = null,
            )
        }
        schedulePreviewRender(debounceMs = 45L)
    }

    fun resetSliders() {
        val preset = _state.value.activePreset
        _state.update {
            it.copy(
                params = preset.params,
                showExportedVideoPlayer = false,
                errorMessage = null,
            )
        }
        schedulePreviewRender(debounceMs = 0L)
    }

    fun toggleBeforeAfter() {
        _state.update { it.copy(showBeforeToggle = !it.showBeforeToggle) }
    }

    fun toggleExportedVideoPlayer() {
        _state.update { it.copy(showExportedVideoPlayer = !it.showExportedVideoPlayer) }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun schedulePreviewRender(debounceMs: Long) {
        val orig = _state.value.originalPreview ?: return
        previewRenderJob?.cancel()
        previewRenderJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            _state.update { it.copy(isRenderingPreview = true) }
            try {
                val cur = _state.value
                val rendered = PhotoRenderer.renderBitmap(
                    source = orig,
                    params = cur.params,
                    subjectMask = if (cur.isVideo) null else cachedPreviewMask,
                )
                _state.update {
                    it.copy(
                        processedPreview = rendered,
                        isRenderingPreview = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isRenderingPreview = false,
                        errorMessage = "Preview render failed: ${t.message}",
                    )
                }
            }
        }
    }

    fun exportMedia() {
        val cur = _state.value
        val uri = cur.mediaUri ?: return
        if (cur.isExporting) return

        exportJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0,
                    exportedUri = null,
                    errorMessage = null,
                    statusMessage = if (cur.isVideo) "Exporting video with OpenGL shader..." else "Rendering full-resolution photo...",
                )
            }
            try {
                val ctx = getApplication<Application>()
                if (cur.isVideo) {
                    val savedUri = VideoExporter.exportVideo(
                        context = ctx,
                        inputUri = uri,
                        params = cur.params,
                        onProgress = { pct ->
                            _state.update { it.copy(exportProgress = pct) }
                        },
                    )
                    _state.update {
                        it.copy(
                            isExporting = false,
                            exportProgress = 100,
                            exportedUri = savedUri,
                            statusMessage = "Saved to Movies/DigiFlash",
                        )
                    }
                } else {
                    _state.update { it.copy(exportProgress = 15) }
                    val fullBmp = PhotoRenderer.loadBitmapWithExif(ctx, uri, maxLongEdge = 0)
                    _state.update { it.copy(exportProgress = 40) }
                    val seg = SubjectSegmenter.segment(fullBmp)
                    _state.update { it.copy(exportProgress = 65) }
                    val rendered = PhotoRenderer.renderBitmap(
                        source = fullBmp,
                        params = cur.params,
                        subjectMask = seg.mask,
                    )
                    fullBmp.recycle()
                    _state.update { it.copy(exportProgress = 85) }
                    val savedUri = PhotoRenderer.saveToGallery(ctx, rendered)
                    rendered.recycle()
                    _state.update {
                        it.copy(
                            isExporting = false,
                            exportProgress = 100,
                            exportedUri = savedUri,
                            statusMessage = "Saved to Pictures/DigiFlash",
                        )
                    }
                }
            } catch (ce: CancellationException) {
                _state.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0,
                        statusMessage = "Export cancelled",
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0,
                        statusMessage = null,
                        errorMessage = "Export failed: ${t.message ?: t::class.java.simpleName}",
                    )
                }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
    }
}
