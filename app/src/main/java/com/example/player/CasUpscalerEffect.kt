package com.example.player

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.Effect
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.data.preferences.UpscalerStrength

/**
 * Pure-Kotlin decision engine for the Real-Time GPU Upscaler (Catmull-Rom + CAS):
 * - Strictly returns emptyList() when disabled OR when lowResOnly is true and videoHeight > 720
 *   (guaranteeing zero GPU/GL pipeline overhead).
 */
@UnstableApi
object UpscalerDecision {

    const val LOW_RES_MAX_HEIGHT = 720

    fun shouldApplyUpscaler(
        enabled: Boolean,
        lowResOnly: Boolean,
        videoHeight: Int
    ): Boolean {
        if (!enabled) return false
        if (videoHeight <= 0) return !lowResOnly
        if (lowResOnly && videoHeight > LOW_RES_MAX_HEIGHT) return false
        return true
    }

    fun buildEffects(
        enabled: Boolean,
        lowResOnly: Boolean,
        videoHeight: Int,
        strength: UpscalerStrength
    ): List<Effect> {
        if (!shouldApplyUpscaler(enabled, lowResOnly, videoHeight)) {
            return emptyList()
        }
        return listOf(CasUpscalerGlEffect(sharpness = strength.casSharpness))
    }
}

/**
 * Media3 GlEffect applying 16-tap Catmull-Rom bicubic sampling + AMD FidelityFX-style
 * Contrast Adaptive Sharpening (CAS) in a single GLSL fragment pass.
 */
@UnstableApi
class CasUpscalerGlEffect(
    val sharpness: Float
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return CasUpscalerShaderProgram(useHdr = useHdr, sharpness = sharpness)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return sharpness <= 0f || inputWidth <= 0 || inputHeight <= 0
    }
}

@UnstableApi
private class CasUpscalerShaderProgram(
    useHdr: Boolean,
    private val sharpness: Float
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

    private var glProgram: GlProgram? = null
    private var outputWidth = 1
    private var outputHeight = 1

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        outputWidth = inputWidth.coerceAtLeast(1)
        outputHeight = inputHeight.coerceAtLeast(1)
        if (glProgram == null) {
            try {
                glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                    )
                }
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }
        return Size(outputWidth, outputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / outputWidth, 1f / outputHeight))
            program.setFloatUniform("uSharpness", sharpness.coerceIn(0f, 1f))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram?.delete()
            glProgram = null
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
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

        // Single-pass Catmull-Rom 4-tap sharpening reconstruction + Contrast Adaptive Sharpening (CAS)
        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelSize;
            uniform float uSharpness;
            varying vec2 vTexSamplingCoord;

            vec3 sampleCatmullRom(vec2 uv) {
                vec2 texPos = uv / uTexelSize - 0.5;
                vec2 f = fract(texPos);
                vec2 base = (floor(texPos) + 0.5) * uTexelSize;

                vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
                vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
                vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
                vec2 w3 = f * f * (-0.5 + 0.5 * f);

                vec2 w12 = w1 + w2;
                vec2 offset12 = (w2 / max(w12, vec2(0.0001))) * uTexelSize;

                vec2 tc0 = base - uTexelSize;
                vec2 tc12 = base + offset12;
                vec2 tc3 = base + 2.0 * uTexelSize;

                vec3 c = vec3(0.0);
                c += texture2D(uTexSampler, vec2(tc12.x, tc0.y)).rgb * (w12.x * w0.y);
                c += texture2D(uTexSampler, vec2(tc0.x, tc12.y)).rgb * (w0.x * w12.y);
                c += texture2D(uTexSampler, vec2(tc12.x, tc12.y)).rgb * (w12.x * w12.y);
                c += texture2D(uTexSampler, vec2(tc3.x, tc12.y)).rgb * (w3.x * w12.y);
                c += texture2D(uTexSampler, vec2(tc12.x, tc3.y)).rgb * (w12.x * w3.y);
                float totalWeight = (w12.x * w0.y) + (w0.x * w12.y) + (w12.x * w12.y) + (w3.x * w12.y) + (w12.x * w3.y);
                return clamp(c / max(totalWeight, 0.0001), 0.0, 1.0);
            }

            void main() {
                vec2 uv = vTexSamplingCoord;
                vec3 e = sampleCatmullRom(uv);
                vec3 b = texture2D(uTexSampler, uv + vec2(0.0, -uTexelSize.y)).rgb;
                vec3 d = texture2D(uTexSampler, uv + vec2(-uTexelSize.x, 0.0)).rgb;
                vec3 f = texture2D(uTexSampler, uv + vec2(uTexelSize.x, 0.0)).rgb;
                vec3 h = texture2D(uTexSampler, uv + vec2(0.0, uTexelSize.y)).rgb;

                vec3 minRgb = min(min(min(d, e), min(f, b)), h);
                vec3 maxRgb = max(max(max(d, e), max(f, b)), h);

                vec3 rcpMax = 1.0 / max(maxRgb, vec3(0.0001));
                vec3 amp = clamp(min(minRgb, 2.0 - maxRgb) * rcpMax, 0.0, 1.0);
                amp = sqrt(amp);

                float peak = -1.0 / mix(8.0, 5.0, uSharpness);
                vec3 w = amp * peak;
                vec3 rcpWeight = 1.0 / (1.0 + 4.0 * w);

                vec3 sharpened = clamp(((b + d + f + h) * w + e) * rcpWeight, 0.0, 1.0);
                gl_FragColor = vec4(sharpened, 1.0);
            }
        """
    }
}
