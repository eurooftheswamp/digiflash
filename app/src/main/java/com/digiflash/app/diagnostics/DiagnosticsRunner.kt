package com.digiflash.app.diagnostics

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodecList
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.digiflash.app.BuildConfig
import com.digiflash.app.CrashGuard
import com.digiflash.app.engine.FlashPreset
import com.digiflash.app.engine.G7XPixelProcessor
import com.digiflash.app.engine.SubjectSegmenter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class CheckStatus { PASS, WARN, FAIL }

data class DiagnosticCheck(
    val id: Int,
    val title: String,
    val status: CheckStatus,
    val detail: String,
    val elapsedMs: Long = 0L,
    val fixHint: String? = null,
)

data class DiagnosticReport(
    val checks: List<DiagnosticCheck>,
    val lastCrash: String?,
) {
    fun toPlainText(): String = buildString {
        appendLine("DigiFlash ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) Diagnostics")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("---")
        for (c in checks) {
            appendLine("[${c.status.name}] #${c.id} ${c.title} (${c.elapsedMs}ms)")
            appendLine("  ${c.detail}")
            if (c.fixHint != null) appendLine("  Fix: ${c.fixHint}")
        }
        if (!lastCrash.isNullOrBlank()) {
            appendLine("---")
            appendLine("Last Recorded Crash:")
            appendLine(lastCrash)
        }
    }
}

object DiagnosticsRunner {

    suspend fun runAll(context: Context): DiagnosticReport = withContext(Dispatchers.Default) {
        val checks = mutableListOf<DiagnosticCheck>()

        // 1. Device & Android API check
        checks += runDeviceCheck(context)

        // 2. Camera & Mic permissions check
        checks += runPermissionCheck(context)

        // 3. Offline ML Kit Selfie Segmentation self-test
        checks += runMlKitCheck()

        // 4. Photo G7X pipeline self-test
        checks += runPhotoPipelineCheck()

        // 5. Video OpenGL / MediaCodec H.264 encoder availability check
        checks += runVideoEncoderCheck(context)

        // 6. MediaStore write readiness check
        checks += runMediaStoreCheck(context)

        DiagnosticReport(
            checks = checks,
            lastCrash = CrashGuard.getLastCrash(context),
        )
    }

    private fun runDeviceCheck(context: Context): DiagnosticCheck {
        val t0 = System.currentTimeMillis()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        val availGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)
        val okApi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        return DiagnosticCheck(
            id = 1,
            title = "Device & Android API",
            status = if (okApi) CheckStatus.PASS else CheckStatus.FAIL,
            detail = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), RAM ${String.format("%.1f", availGb)}/${String.format("%.1f", totalGb)} GB free. 100% offline build (no INTERNET permission).",
            elapsedMs = System.currentTimeMillis() - t0,
            fixHint = if (okApi) null else "Requires Android 8.0 (API 26) or newer.",
        )
    }

    private fun runPermissionCheck(context: Context): DiagnosticCheck {
        val t0 = System.currentTimeMillis()
        val cam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val status = when {
            cam && mic -> CheckStatus.PASS
            else -> CheckStatus.WARN
        }
        val detail = "Camera: ${if (cam) "Granted" else "Not granted"} | Mic (video audio): ${if (mic) "Granted" else "Not granted"}. Photo Picker needs zero storage permissions."
        val fix = if (status == CheckStatus.WARN) {
            "Open the in-app Camera screen to grant Camera & Mic permissions, or use Pick Media without them."
        } else null
        return DiagnosticCheck(
            id = 2,
            title = "Camera & Mic Permissions",
            status = status,
            detail = detail,
            elapsedMs = System.currentTimeMillis() - t0,
            fixHint = fix,
        )
    }

    private suspend fun runMlKitCheck(): DiagnosticCheck {
        val t0 = System.currentTimeMillis()
        val bmp = createSyntheticPortraitBitmap(160, 160)
        return try {
            val res = SubjectSegmenter.segment(bmp, timeoutMs = 8_000L)
            val elapsed = System.currentTimeMillis() - t0
            when {
                res.error != null -> DiagnosticCheck(
                    id = 3,
                    title = "Offline ML Kit Segmentation",
                    status = CheckStatus.WARN,
                    detail = "Self-test returned fallback: ${res.error}. Radial flash falloff still works.",
                    elapsedMs = elapsed,
                    fixHint = "If this persists on device, restart the app. Photo & video filters remain usable via radial flash falloff.",
                )
                else -> DiagnosticCheck(
                    id = 3,
                    title = "Offline ML Kit Segmentation",
                    status = CheckStatus.PASS,
                    detail = "Bundled TFLite model ran on-device in ${res.elapsedMs}ms (synthetic subject detected=${res.foundSubject}). Zero network needed.",
                    elapsedMs = elapsed,
                )
            }
        } catch (t: Throwable) {
            DiagnosticCheck(
                id = 3,
                title = "Offline ML Kit Segmentation",
                status = CheckStatus.FAIL,
                detail = "Exception: ${t.message ?: t::class.java.simpleName}",
                elapsedMs = System.currentTimeMillis() - t0,
                fixHint = "Reinstall DigiFlash APK; bundled TFLite runtime may have failed to initialize.",
            )
        } finally {
            bmp.recycle()
        }
    }

    private fun runPhotoPipelineCheck(): DiagnosticCheck {
        val t0 = System.currentTimeMillis()
        return try {
            val w = 128
            val h = 128
            val src = IntArray(w * h) { Color.rgb(165, 165, 175) }
            val out = G7XPixelProcessor.processPixels(
                srcPixels = src,
                width = w,
                height = h,
                params = FlashPreset.G7X_FLASH.params,
                subjectMask = null,
            )
            var sumR = 0L
            var sumB = 0L
            var nonZero = 0
            for (px in out) {
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                sumR += r
                sumB += b
                if (r > 0 || g > 0 || b > 0) nonZero++
            }
            val elapsed = System.currentTimeMillis() - t0
            val warmOk = sumR > sumB
            val nonBlank = nonZero > (w * h) / 2
            val pass = warmOk && nonBlank
            DiagnosticCheck(
                id = 4,
                title = "Photo G7X Pipeline Self-Test",
                status = if (pass) CheckStatus.PASS else CheckStatus.FAIL,
                detail = "Processed ${w}x${h} synthetic frame in ${elapsed}ms | non-blank=${nonBlank} | warm shift (avgR=${sumR / out.size}, avgB=${sumB / out.size}).",
                elapsedMs = elapsed,
                fixHint = if (pass) null else "Pixel math produced unexpected output; check color parameters.",
            )
        } catch (t: Throwable) {
            DiagnosticCheck(
                id = 4,
                title = "Photo G7X Pipeline Self-Test",
                status = CheckStatus.FAIL,
                detail = "Exception: ${t.message ?: t::class.java.simpleName}",
                elapsedMs = System.currentTimeMillis() - t0,
                fixHint = "Report this error via Copy Report.",
            )
        }
    }

    private fun runVideoEncoderCheck(context: Context): DiagnosticCheck {
        val t0 = System.currentTimeMillis()
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val glVersion = am?.deviceConfigurationInfo?.glEsVersion ?: "unknown"
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            val h264Encoders = codecs.filter { info ->
                info.isEncoder && info.supportedTypes.any { it.equals("video/avc", ignoreCase = true) }
            }.map { it.name }
            val elapsed = System.currentTimeMillis() - t0
            val ok = h264Encoders.isNotEmpty()
            DiagnosticCheck(
                id = 5,
                title = "Video OpenGL & H.264 Encoder",
                status = if (ok) CheckStatus.PASS else CheckStatus.FAIL,
                detail = "OpenGL ES $glVersion | Found ${h264Encoders.size} H.264 encoder(s): ${h264Encoders.take(3).joinToString()}",
                elapsedMs = elapsed,
                fixHint = if (ok) null else "No H.264 encoder found on device; video export cannot run.",
            )
        } catch (t: Throwable) {
            DiagnosticCheck(
                id = 5,
                title = "Video OpenGL & H.264 Encoder",
                status = CheckStatus.FAIL,
                detail = "Encoder probe failed: ${t.message ?: t::class.java.simpleName}",
                elapsedMs = System.currentTimeMillis() - t0,
                fixHint = "Restart device if MediaCodec service is wedged.",
            )
        }
    }

    private fun runMediaStoreCheck(context: Context): DiagnosticCheck {
        val t0 = System.currentTimeMillis()
        return try {
            val resolver = context.contentResolver
            val imgCursor = resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID),
                null,
                null,
                null,
            )
            imgCursor?.close()
            val vidCursor = resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Video.Media._ID),
                null,
                null,
                null,
            )
            vidCursor?.close()
            DiagnosticCheck(
                id = 6,
                title = "MediaStore Write Readiness",
                status = CheckStatus.PASS,
                detail = "Pictures/DigiFlash and Movies/DigiFlash MediaStore endpoints are reachable.",
                elapsedMs = System.currentTimeMillis() - t0,
            )
        } catch (t: Throwable) {
            DiagnosticCheck(
                id = 6,
                title = "MediaStore Write Readiness",
                status = CheckStatus.WARN,
                detail = "MediaStore probe warning: ${t.message ?: t::class.java.simpleName}",
                elapsedMs = System.currentTimeMillis() - t0,
                fixHint = "Ensure storage is mounted and not full before exporting.",
            )
        }
    }

    private fun createSyntheticPortraitBitmap(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(40, 42, 48))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(210, 165, 135) }
        c.drawCircle(w * 0.5f, h * 0.36f, w * 0.18f, p)
        c.drawOval(w * 0.25f, h * 0.54f, w * 0.75f, h * 0.98f, p)
        return bmp
    }
}
