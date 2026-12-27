package com.cloud123.app.ui.player

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.C
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/**
 * 杜比视界 Profile 5（IPTPQc2）无原生 DV 解码器时的 GPU 色彩校正特效：
 * 将被 SurfaceTexture 误按 YCbCr→RGB 展开的信号反解回 (I, P, T)，
 * 再经 IPT→L'M'S' → PQ EOTF → BT.2020 → BT.709 → 亮度保留色调映射 → sRGB 输出，
 * 消除经典偏紫/偏绿现象。仅在设备缺少 `video/dolby-vision` 解码器且轨道为 Profile 5 时挂载。
 */
@UnstableApi
class DolbyVisionProfile5Effect(
    val colorSpace: Int = C.COLOR_SPACE_BT2020,
    val colorRange: Int = C.COLOR_RANGE_FULL,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return DolbyVisionProfile5ShaderProgram(useHdr, colorSpace, colorRange)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DolbyVisionProfile5Effect) return false
        return colorSpace == other.colorSpace && colorRange == other.colorRange
    }

    override fun hashCode(): Int = 31 * colorSpace + colorRange
}

@UnstableApi
private class DolbyVisionProfile5ShaderProgram(
    useHdr: Boolean,
    private val colorSpace: Int,
    private val colorRange: Int,
) : BaseGlShaderProgram(useHdr, /* inputTexturePoolCapacity = */ 1) {

    private val glProgram: GlProgram = try {
        GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
            setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
            setBufferAttribute(
                "aTexSamplingCoord",
                GlUtil.getTextureCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
        }
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val luma = DolbyVisionSupport.lumaWeightsForColorSpace(colorSpace)
            val limited = if (DolbyVisionSupport.isLimitedRange(colorRange)) 1.0f else 0.0f
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatsUniform("uLumaWeights", luma)
            glProgram.setFloatUniform("uIsLimitedRange", limited)
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            attribute vec4 aTexSamplingCoord;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = aTexSamplingCoord.xy;
            }
        """

        // 注意：GLSL mat3 构造器按列主序传参。
        private const val FRAGMENT_SHADER = """
            precision highp float;
            uniform sampler2D uTexSampler;
            uniform vec3 uLumaWeights;
            uniform float uIsLimitedRange;
            varying vec2 vTexSamplingCoord;

            const float PQ_M1 = 0.1593017578125;
            const float PQ_M2 = 78.84375;
            const float PQ_C1 = 0.8359375;
            const float PQ_C2 = 18.8515625;
            const float PQ_C3 = 18.6875;

            // libplacebo pl_ipt_ipt2lms (columns)
            const mat3 IPT_TO_LMS = mat3(
                1.00000000,  1.00000000,  1.00000000,
                0.09756893, -0.11387649,  0.03261511,
                0.20522643,  0.13321716, -0.67688718
            );

            // libplacebo pl_ipt_lms2rgb(BT.2020) (columns)
            const mat3 LMS_TO_BT2020 = mat3(
                3.436815, -0.791058, -0.025727,
               -2.506774,  1.983602, -0.099142,
                0.069952, -0.192545,  1.124874
            );

            // ITU-R BT.2020 -> BT.709 linear (columns)
            const mat3 BT2020_TO_BT709 = mat3(
                1.660491, -0.124550, -0.018151,
               -0.587641,  1.132900, -0.100579,
               -0.072850, -0.008349,  1.118730
            );

            vec3 pqEotfNits(vec3 v) {
                vec3 p = pow(clamp(v, 0.0, 1.0), vec3(1.0 / PQ_M2));
                vec3 num = max(p - vec3(PQ_C1), vec3(0.0));
                vec3 den = max(vec3(PQ_C2) - vec3(PQ_C3) * p, vec3(1e-6));
                return pow(num / den, vec3(1.0 / PQ_M1)) * 10000.0;
            }

            vec3 toneMapBt709(vec3 lin) {
                vec3 pos = max(lin, vec3(0.0));
                // 按 BT.709 亮度做 Reinhard 扩展映射，保留高光细节与色相，避免肤色发灰
                float luma = dot(pos, vec3(0.2126, 0.7152, 0.0722));
                if (luma <= 1e-6) return vec3(0.0);
                float maxWhite = 6.0;
                float mapped = (luma * (1.0 + luma / (maxWhite * maxWhite))) / (1.0 + luma);
                return clamp(pos * (mapped / luma), 0.0, 1.0);
            }

            vec3 linearToSrgb(vec3 c) {
                vec3 low = c * 12.92;
                vec3 high = 1.055 * pow(max(c, vec3(0.0)), vec3(1.0 / 2.4)) - 0.055;
                return clamp(mix(low, high, step(vec3(0.0031308), c)), 0.0, 1.0);
            }

            void main() {
                vec4 sampled = texture2D(uTexSampler, vTexSamplingCoord);
                vec3 rgb = sampled.rgb;

                // 1) 反解 SurfaceTexture 的错误 YCbCr -> RGB 变换，还原原始 (I, P, T)
                float kr = uLumaWeights.x;
                float kg = uLumaWeights.y;
                float kb = uLumaWeights.z;
                float y = dot(rgb, vec3(kr, kg, kb));
                float cb = (rgb.b - y) / (2.0 * (1.0 - kb));
                float cr = (rgb.r - y) / (2.0 * (1.0 - kr));

                if (uIsLimitedRange > 0.5) {
                    y = y * (219.0 / 255.0) + (16.0 / 255.0);
                    cb = cb * (224.0 / 255.0);
                    cr = cr * (224.0 / 255.0);
                }

                // 2) (I, P, T) -> L'M'S' -> PQ EOTF -> linear BT.2020 (nits)
                vec3 lmsPq = IPT_TO_LMS * vec3(y, cb, cr);
                vec3 lmsLin = pqEotfNits(lmsPq);
                vec3 bt2020Nits = LMS_TO_BT2020 * lmsLin;

                // 3) BT.2020 -> BT.709 (以 203 nits 为 SDR 参考白点) -> 色调映射 -> sRGB
                vec3 bt709Lin = (BT2020_TO_BT709 * bt2020Nits) / 203.0;
                vec3 mapped = toneMapBt709(bt709Lin);
                gl_FragColor = vec4(linearToSrgb(mapped), sampled.a);
            }
        """
    }
}
