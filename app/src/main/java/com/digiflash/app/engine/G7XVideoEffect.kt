package com.digiflash.app.engine

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/**
 * Hardware-accelerated OpenGL ES 2.0 Media3 GlEffect implementing the exact
 * DigiFlash G7X direct-flash pipeline for offline video export.
 */
@UnstableApi
class G7XVideoEffect(
    private val params: FlashParams,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return G7XGlShaderProgram(params.clamped(), useHdr)
    }
}

@UnstableApi
private class G7XGlShaderProgram(
    private val params: FlashParams,
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity= */ 1) {

    private val glProgram: GlProgram
    private var frameWidth: Int = 1
    private var frameHeight: Int = 1

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
        } catch (e: Exception) {
            throw VideoFrameProcessingException("Failed to compile DigiFlash GL shader", e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        frameWidth = inputWidth.coerceAtLeast(1)
        frameHeight = inputHeight.coerceAtLeast(1)
        return Size(frameWidth, frameHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatUniform("uFlashPop", params.flashPop)
            glProgram.setFloatUniform("uBgFalloff", params.bgFalloff)
            glProgram.setFloatUniform("uWarmth", params.warmth)
            glProgram.setFloatUniform("uContrast", params.contrast)
            glProgram.setFloatUniform("uVignette", params.vignette)
            glProgram.setFloatUniform("uGrain", params.grain)
            glProgram.setFloatUniform("uRedWash", params.redWash)
            val aspect = frameWidth.toFloat() / frameHeight.toFloat()
            glProgram.setFloatUniform("uAspect", aspect)
            val timeSec = ((presentationTimeUs / 1_000_000.0) % 1000.0).toFloat()
            glProgram.setFloatUniform("uTime", timeSec)
            glProgram.bindAttributesAndUniforms()

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: Exception) {
            throw VideoFrameProcessingException("DigiFlash GL drawFrame failed", e)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform float uFlashPop;
            uniform float uBgFalloff;
            uniform float uWarmth;
            uniform float uContrast;
            uniform float uVignette;
            uniform float uGrain;
            uniform float uRedWash;
            uniform float uAspect;
            uniform float uTime;
            varying vec2 vTexSamplingCoord;

            float sCurve(float v, float slope) {
                float c = clamp(v, 0.0, 1.4);
                float rolled = c > 0.72 ? 0.72 + (c - 0.72) / (1.0 + (c - 0.72) * 2.6) : c;
                float cl = clamp(rolled, 0.0, 1.0);
                float pivot = 0.46;
                if (cl < pivot) {
                    return pivot * pow(cl / pivot, slope);
                } else {
                    return 1.0 - (1.0 - pivot) * pow((1.0 - cl) / (1.0 - pivot), slope);
                }
            }

            float hashNoise(vec2 p, float t) {
                vec3 p3 = fract(vec3(p.xyx) * 0.1031 + t * 0.017);
                p3 += dot(p3, p3.yzx + 33.33);
                return fract((p3.x + p3.y) * p3.z) * 2.0 - 1.0;
            }

            void main() {
                vec4 src = texture2D(uTexSampler, vTexSamplingCoord);
                vec3 rgb = src.rgb;

                // 1. Center-weighted direct-flash pop & background falloff
                vec2 uv = vTexSamplingCoord;
                float dxFlash = (uv.x - 0.50) * 2.0 * (uAspect > 1.0 ? 1.0 : max(uAspect, 0.65));
                float dyFlash = (uv.y - 0.46) * 2.0;
                float rFlash = length(vec2(dxFlash, dyFlash));
                float radial = clamp(1.0 - pow(rFlash / 1.05, 1.65), 0.0, 1.0);

                float fg = radial;
                float bg = 1.0 - radial;

                float luma0 = dot(rgb, vec3(0.299, 0.587, 0.114));
                float basePull = 1.0 - uBgFalloff * 0.16;
                float flashGain = 1.0 + uFlashPop * 0.26 * fg;
                float bgDarken = 1.0 - uBgFalloff * 0.54 * bg;
                float spec = max(0.0, luma0 - 0.60) * uFlashPop * 0.22 * fg;

                rgb = rgb * (basePull * flashGain * bgDarken) + vec3(spec, spec * 0.96, spec * 0.88);

                // 2. Crushed blacks + hard-edged digicam S-curve
                float blackCrush = uContrast * 0.075;
                float invSpan = 1.0 / (1.0 - blackCrush);
                rgb = max(vec3(0.0), (rgb - vec3(blackCrush)) * invSpan);
                float slope = 1.0 + uContrast * 0.64;
                rgb = vec3(
                    sCurve(rgb.r, slope),
                    sCurve(rgb.g, slope),
                    sCurve(rgb.b, slope)
                );

                // 3. Warm bronzed digicam color grade
                float luma1 = dot(rgb, vec3(0.299, 0.587, 0.114));
                float midWeight = clamp(1.0 - abs(luma1 - 0.48) * 2.1, 0.0, 1.0);
                float bronze = uWarmth * 0.055 * midWeight;

                rgb.r = rgb.r * (1.0 + uWarmth * 0.16) + bronze;
                rgb.g = rgb.g * (1.0 + uWarmth * 0.01) + bronze * 0.35;
                rgb.b = rgb.b * (1.0 - uWarmth * 0.22) - bronze * 0.30;

                if (uRedWash > 0.001) {
                    rgb.r *= (1.0 + uRedWash * 0.34);
                    rgb.g *= (1.0 - uRedWash * 0.24);
                    rgb.b *= (1.0 - uRedWash * 0.42);
                }

                float satBoost = 1.0 + uWarmth * 0.16 + uContrast * 0.08;
                float luma2 = dot(rgb, vec3(0.299, 0.587, 0.114));
                rgb = vec3(luma2) + (rgb - vec3(luma2)) * satBoost;

                // 4. Short-throw dark vignette
                vec2 vigVec = (uv - vec2(0.5)) * 2.0;
                float dVig = length(vigVec) * 0.70710677;
                float vigDrop = smoothstep(0.30, 1.12, dVig);
                rgb *= (1.0 - uVignette * 0.78 * vigDrop);

                // 5. Fine per-frame digital sensor grain
                float grainAmp = uGrain * 0.105;
                if (grainAmp > 0.0005) {
                    float n = hashNoise(gl_FragCoord.xy, uTime) * grainAmp * (0.65 + 0.35 * (1.0 - clamp(luma2, 0.0, 1.0)));
                    rgb += vec3(n);
                }

                gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), src.a);
            }
        """
    }
}
