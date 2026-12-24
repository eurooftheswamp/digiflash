package com.digiflash.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.digiflash.app.engine.FlashPreset
import com.digiflash.app.engine.G7XPixelProcessor
import java.util.Calendar
import kotlin.math.roundToInt

@UnstableApi
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onOpenCamera: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    var holdingBefore by remember { mutableStateOf(false) }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: ""
            val isVid = mime.startsWith("video/")
            viewModel.loadMedia(uri, isVideo = isVid)
        }
    }

    val todayStamp = remember {
        val cal = Calendar.getInstance()
        G7XPixelProcessor.formatDateStamp(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        // Top Digicam Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "DIGIFLASH",
                    color = TextPrimary,
                    fontWeight = FontWeight.Black,
                    fontSize = 18.sp,
                    letterSpacing = 2.sp,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .background(AmberSoft, RoundedCornerShape(6.dp))
                        .border(1.dp, AmberAccent, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (state.mediaUri == null) "OFFLINE" else if (state.isVideo) "VIDEO" else "PHOTO",
                        color = AmberAccent,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenCamera) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Camera", tint = AmberAccent)
                }
                IconButton(onClick = onOpenDiagnostics) {
                    Icon(Icons.Default.Build, contentDescription = "Diagnostics", tint = TextMuted)
                }
            }
        }

        // Error Banner (safe, dismissible)
        if (state.errorMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .background(Color(0xFF3A1419), RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0xFFFF5A5F), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = state.errorMessage ?: "",
                    color = Color(0xFFFFB3B6),
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { viewModel.dismissError() }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
        }

        // Preview Stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.05f)
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(CardBg)
                .border(1.dp, SubtleBorder, RoundedCornerShape(14.dp))
                .pointerInput(state.originalPreview) {
                    detectTapGestures(
                        onPress = {
                            if (state.originalPreview != null && !state.showExportedVideoPlayer) {
                                holdingBefore = true
                                tryAwaitRelease()
                                holdingBefore = false
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val showingBefore = holdingBefore || state.showBeforeToggle
            val displayBmp = if (showingBefore) state.originalPreview else (state.processedPreview ?: state.originalPreview)

            when {
                state.showExportedVideoPlayer && state.exportedUri != null -> {
                    ExportedVideoPlayer(
                        uri = state.exportedUri!!,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                displayBmp != null -> {
                    Image(
                        bitmap = displayBmp.asImageBitmap(),
                        contentDescription = if (showingBefore) "Original preview" else "DigiFlash preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Top-left Before/After badge
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .background(Color(0xBB0D0D0F), RoundedCornerShape(8.dp))
                            .border(1.dp, if (showingBefore) TextMuted else AmberAccent, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (showingBefore) "BEFORE · ORIGINAL" else "AFTER · ${state.activePreset.label.uppercase()}",
                            color = if (showingBefore) TextPrimary else AmberAccent,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                        )
                    }

                    // Top-right Before/After toggle button
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xBB0D0D0F))
                            .border(1.dp, SubtleBorder, RoundedCornerShape(8.dp))
                            .clickable { viewModel.toggleBeforeAfter() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Compare,
                                contentDescription = "Compare",
                                tint = if (state.showBeforeToggle) AmberAccent else TextPrimary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Compare",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    // Bottom mask status / hold hint
                    if (state.maskModeLabel.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp)
                                .background(Color(0xAA0D0D0F), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "${state.maskModeLabel} · Hold to compare",
                                color = TextMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
                else -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Text(
                            text = "Direct-Flash Digicam Look",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Pick a photo or video from your gallery, or shoot directly with the in-app camera. 100% offline.",
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    mediaPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AmberAccent, contentColor = Color.Black),
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick Photo / Video", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(onClick = onOpenCamera) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Camera", color = TextPrimary)
                            }
                        }
                    }
                }
            }

            if (state.isLoadingMedia || state.isRenderingPreview) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .background(Color(0xCC0D0D0F), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = AmberAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (state.isLoadingMedia) "Loading..." else "Updating...",
                            color = TextPrimary,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }

        // Export progress bar or status pill
        if (state.isExporting) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .background(CardBg, RoundedCornerShape(10.dp))
                    .border(1.dp, AmberAccent, RoundedCornerShape(10.dp))
                    .padding(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${state.statusMessage ?: "Exporting..."} (${state.exportProgress}%)",
                        color = AmberAccent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "CANCEL",
                        color = Color(0xFFFF6B6B),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clickable { viewModel.cancelExport() }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (state.exportProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = AmberAccent,
                    trackColor = ElevatedBg,
                )
            }
        } else if (state.statusMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.statusMessage ?: "",
                    color = Color(0xFF3DDC84),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (state.isVideo && state.exportedUri != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(AmberSoft)
                            .clickable { viewModel.toggleExportedVideoPlayer() }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = AmberAccent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = if (state.showExportedVideoPlayer) "Back to Frame" else "Play Exported",
                            color = AmberAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // Controls Panel (Presets + 6 Sliders + Date Stamp + Reset)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.95f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            // 5 Presets Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlashPreset.entries.forEach { preset ->
                    val selected = state.activePreset == preset
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) AmberSoft else CardBg)
                            .border(1.dp, if (selected) AmberAccent else SubtleBorder, RoundedCornerShape(10.dp))
                            .clickable { viewModel.selectPreset(preset) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = preset.label,
                            color = if (selected) AmberAccent else TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = preset.subtitle,
                            color = TextMuted,
                            fontSize = 10.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 6 Tunable Sliders
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardBg, RoundedCornerShape(12.dp))
                    .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                ParamSlider("Flash Pop", state.params.flashPop) { v ->
                    viewModel.updateParams { it.copy(flashPop = v) }
                }
                ParamSlider("Background Falloff", state.params.bgFalloff) { v ->
                    viewModel.updateParams { it.copy(bgFalloff = v) }
                }
                ParamSlider("Warmth", state.params.warmth) { v ->
                    viewModel.updateParams { it.copy(warmth = v) }
                }
                ParamSlider("Contrast", state.params.contrast) { v ->
                    viewModel.updateParams { it.copy(contrast = v) }
                }
                ParamSlider("Vignette", state.params.vignette) { v ->
                    viewModel.updateParams { it.copy(vignette = v) }
                }
                ParamSlider("Grain", state.params.grain) { v ->
                    viewModel.updateParams { it.copy(grain = v) }
                }

                // Date Stamp toggle + Reset Sliders
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = state.params.dateStamp,
                            onCheckedChange = { checked ->
                                viewModel.updateParams { it.copy(dateStamp = checked) }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = AmberAccent,
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Date Stamp", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "$todayStamp (photo)",
                                color = AmberAccent,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            )
                        }
                    }

                    OutlinedButton(onClick = { viewModel.resetSliders() }) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Reset", color = TextPrimary, fontSize = 12.sp)
                    }
                }
            }
        }

        // Bottom Action Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg)
                .border(1.dp, SubtleBorder)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = {
                    mediaPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Pick", color = TextPrimary, fontSize = 13.sp)
            }

            Button(
                onClick = { viewModel.exportMedia() },
                enabled = state.mediaUri != null && !state.isExporting && !state.isLoadingMedia,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmberAccent,
                    contentColor = Color.Black,
                ),
                modifier = Modifier.weight(1.3f),
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (state.isVideo) "Export MP4" else "Save JPG",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }

            OutlinedButton(
                onClick = {
                    val outUri = state.exportedUri ?: return@OutlinedButton
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = if (state.isVideo) "video/mp4" else "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, outUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share DigiFlash"))
                },
                enabled = state.exportedUri != null,
                modifier = Modifier.weight(0.9f),
            ) {
                Icon(
                    Icons.Default.Share,
                    contentDescription = null,
                    tint = if (state.exportedUri != null) AmberAccent else TextMuted,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("Share", color = if (state.exportedUri != null) TextPrimary else TextMuted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ParamSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                text = "${(value * 100f).roundToInt()}",
                color = AmberAccent,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = AmberAccent,
                activeTrackColor = AmberAccent,
                inactiveTrackColor = ElevatedBg,
            ),
            modifier = Modifier.height(30.dp),
        )
    }
}

@UnstableApi
@Composable
private fun ExportedVideoPlayer(
    uri: Uri,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = ExoPlayer.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = modifier,
    )
}
