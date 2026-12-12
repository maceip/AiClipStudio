package com.clipstudio.core.media.avatar

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings

/**
 * Media3 BitmapOverlay that composites the latest LiteRT-synthesized 96x64 mouth-region Bitmap
 * over the base portrait video frame at the anchor mouth coordinates.
 */
@OptIn(UnstableApi::class)
class AvatarMouthBitmapOverlay(
  private val mouthBitmapProvider: () -> Bitmap?,
  private val anchorX: Float = 0f,
  private val anchorY: Float = -0.18f,
  private val scaleFactor: Float = 0.26f,
) : BitmapOverlay() {

  private var fallbackTransparentBitmap: Bitmap? = null

  private fun fallbackBitmap(): Bitmap =
    fallbackTransparentBitmap?.takeUnless { it.isRecycled }
      ?: Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).also { fallbackTransparentBitmap = it }

  override fun getBitmap(presentationTimeUs: Long): Bitmap =
    mouthBitmapProvider()?.takeUnless { it.isRecycled } ?: fallbackBitmap()

  override fun release() {
    fallbackTransparentBitmap?.let { if (!it.isRecycled) it.recycle() }
    fallbackTransparentBitmap = null
    super.release()
  }

  override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings =
    StaticOverlaySettings.Builder()
      .setBackgroundFrameAnchor(anchorX, anchorY)
      .setOverlayFrameAnchor(0f, 0f)
      .setScale(scaleFactor, scaleFactor)
      .setAlphaScale(0.96f)
      .build()
}

/**
 * Custom Media3 GlEffect + BaseGlShaderProgram running an OpenGL ES 2.0 fragment shader on the
 * ExoPlayer/Transformer video pipeline to apply subtle studio newsroom color grade & vignette
 * around the composited avatar portrait.
 */
@OptIn(UnstableApi::class)
class AvatarStudioGlEffect(
  private val vignetteStrength: Float = 0.22f,
) : GlEffect {

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
    AvatarStudioGlShaderProgram(useHdr = useHdr, vignetteStrength = vignetteStrength)
}

@OptIn(UnstableApi::class)
private class AvatarStudioGlShaderProgram(
  useHdr: Boolean,
  private val vignetteStrength: Float,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity= */ 1) {

  private val glProgram: GlProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)

  init {
    glProgram.setBufferAttribute(
      "aFramePosition",
      GlUtil.getNormalizedCoordinateBounds(),
      GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
    )
    glProgram.setFloatUniform("uVignetteStrength", vignetteStrength)
  }

  override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(inputWidth, inputHeight)

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    try {
      glProgram.use()
      glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex= */ 0)
      glProgram.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /* first= */ 0, /* count= */ 4)
      GlUtil.checkGlError()
    } catch (e: GlUtil.GlException) {
      throw VideoFrameProcessingException(e, presentationTimeUs)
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
      varying vec2 vTexSamplingCoord;
      void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
      }
    """

    private const val FRAGMENT_SHADER = """
      precision mediump float;
      uniform sampler2D uTexSampler;
      uniform float uVignetteStrength;
      varying vec2 vTexSamplingCoord;
      void main() {
        vec4 color = texture2D(uTexSampler, vTexSamplingCoord);
        vec2 centered = vTexSamplingCoord - vec2(0.5, 0.5);
        float dist = length(centered);
        float vignette = 1.0 - smoothstep(0.32, 0.78, dist) * uVignetteStrength;
        // Subtle studio contrast & chartreuse rim warmth
        vec3 graded = mix(color.rgb, color.rgb * vec3(1.01, 1.02, 0.99), 0.35) * vignette;
        gl_FragColor = vec4(graded, color.a);
      }
    """
  }
}

/**
 * Convenience builder that pairs the LiteRT mouth-region OverlayEffect with the custom GPU
 * AvatarStudioGlEffect for real-time ExoPlayer preview and Media3 Transformer export.
 */
@OptIn(UnstableApi::class)
object AvatarMedia3EffectFactory {
  fun createPreviewEffects(mouthBitmapProvider: () -> Bitmap?): List<Effect> = listOf(
    OverlayEffect(listOf(AvatarMouthBitmapOverlay(mouthBitmapProvider))),
    AvatarStudioGlEffect(vignetteStrength = 0.24f),
  )
}
