package com.islandworld.world

import com.google.android.filament.Engine
import com.google.android.filament.IndirectLight
import com.google.android.filament.Skybox
import com.google.android.filament.Texture
import com.google.android.filament.utils.IBLPrefilterContext
import com.islandworld.terrain.Noise2D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedurally synthesizes a sunlit tropical skybox and physically prefiltered IBL
 * (with automatic SH + solid-skybox fallback if GPU IBL prefiltering is unavailable).
 */
class SkyEnvironmentNode(
    private val engine: Engine,
    sunDirection: FloatArray
) {
    val skybox: Skybox
    val indirectLight: IndirectLight

    private var skyboxCubemap: Texture? = null
    private var reflectionCubemap: Texture? = null

    init {
        val sunLen = sqrt(
            sunDirection[0] * sunDirection[0] +
                sunDirection[1] * sunDirection[1] +
                sunDirection[2] * sunDirection[2]
        ).coerceAtLeast(1e-5f)

        // Direction *towards* the sun in the sky is opposite the directional light propagation vector
        val toSunX = -sunDirection[0] / sunLen
        val toSunY = -sunDirection[1] / sunLen
        val toSunZ = -sunDirection[2] / sunLen

        var builtSkybox: Skybox? = null
        var builtIbl: IndirectLight? = null

        var equirect: Texture? = null
        var context: IBLPrefilterContext? = null
        var equirectToCube: IBLPrefilterContext.EquirectangularToCubemap? = null
        var specularFilter: IBLPrefilterContext.SpecularFilter? = null

        try {
            equirect = createProceduralSkyEquirectTexture(toSunX, toSunY, toSunZ)
            context = IBLPrefilterContext(engine)
            equirectToCube = IBLPrefilterContext.EquirectangularToCubemap(context)
            val skyCube = equirectToCube.run(equirect)

            specularFilter = IBLPrefilterContext.SpecularFilter(context)
            val reflections = specularFilter.run(skyCube)

            skyboxCubemap = skyCube
            reflectionCubemap = reflections

            builtSkybox = Skybox.Builder()
                .environment(skyCube)
                .build(engine)

            // 3-band spherical harmonics irradiance matching tropical sky + ocean bounce
            val irradianceSh = floatArrayOf(
                0.76f, 0.88f, 1.02f,   // L0,0 (ambient sky radiance)
                0.24f, 0.30f, 0.38f,   // L1,-1 (Y: bright sky above, softer water bounce below)
                0.08f, 0.09f, 0.10f,   // L1,0
                -0.12f, -0.11f, -0.09f, // L1,1
                0.01f, 0.01f, 0.01f,
                0.02f, 0.02f, 0.03f,
                0.04f, 0.05f, 0.06f,
                -0.02f, -0.02f, -0.02f,
                0.02f, 0.02f, 0.02f
            )

            builtIbl = IndirectLight.Builder()
                .reflections(reflections)
                .irradiance(3, irradianceSh)
                .intensity(36_000f)
                .build(engine)
        } catch (_: Throwable) {
            skyboxCubemap?.let { engine.destroyTexture(it) }
            reflectionCubemap?.let { engine.destroyTexture(it) }
            skyboxCubemap = null
            reflectionCubemap = null
        } finally {
            specularFilter?.destroy()
            equirectToCube?.destroy()
            context?.destroy()
            equirect?.let { engine.destroyTexture(it) }
        }

        if (builtSkybox == null || builtIbl == null) {
            // Graceful mobile driver fallback
            builtSkybox?.let { engine.destroySkybox(it) }
            builtIbl?.let { engine.destroyIndirectLight(it) }

            builtSkybox = Skybox.Builder()
                .color(0.42f, 0.71f, 0.94f, 1.0f)
                .build(engine)

            val fallbackSh = floatArrayOf(
                0.76f, 0.88f, 1.02f,
                0.24f, 0.30f, 0.38f,
                0.08f, 0.09f, 0.10f,
                -0.12f, -0.11f, -0.09f,
                0.01f, 0.01f, 0.01f,
                0.02f, 0.02f, 0.03f,
                0.04f, 0.05f, 0.06f,
                -0.02f, -0.02f, -0.02f,
                0.02f, 0.02f, 0.02f
            )
            builtIbl = IndirectLight.Builder()
                .irradiance(3, fallbackSh)
                .intensity(34_000f)
                .build(engine)
        }

        skybox = builtSkybox
        indirectLight = builtIbl
    }

    fun destroy() {
        engine.destroySkybox(skybox)
        engine.destroyIndirectLight(indirectLight)
        skyboxCubemap?.let { engine.destroyTexture(it) }
        reflectionCubemap?.let { engine.destroyTexture(it) }
    }

    private fun createProceduralSkyEquirectTexture(
        toSunX: Float,
        toSunY: Float,
        toSunZ: Float
    ): Texture {
        val width = 256
        val height = 128
        val cloudNoise = Noise2D(6143L)

        // RGBA16F (8 bytes per pixel) with full mip pyramid required by EquirectangularToCubemap
        val buffer = ByteBuffer.allocateDirect(width * height * 8).order(ByteOrder.nativeOrder())

        for (py in 0 until height) {
            val v = (py + 0.5f) / height
            val phi = v * PI.toFloat() // 0 = zenith (+Y), PI = nadir (-Y)
            val sinPhi = sin(phi)
            val dirY = cos(phi)

            for (px in 0 until width) {
                val u = (px + 0.5f) / width
                val theta = (u - 0.5f) * (2f * PI.toFloat())
                // Matches Filament EquirectangularToCubemap (mirror = true) so skybox sun aligns with sunDirection
                val dirX = -sinPhi * sin(theta)
                val dirZ = sinPhi * cos(theta)

                val (r, g, b) = evaluateSkyRadiance(
                    dirX, dirY, dirZ,
                    toSunX, toSunY, toSunZ,
                    cloudNoise
                )

                buffer.putShort(floatToHalfBits(r))
                buffer.putShort(floatToHalfBits(g))
                buffer.putShort(floatToHalfBits(b))
                buffer.putShort(floatToHalfBits(1.0f))
            }
        }
        buffer.flip()

        val texture = Texture.Builder()
            .width(width)
            .height(height)
            .levels(0xff)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA16F)
            .usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE)
            .build(engine)

        val descriptor = Texture.PixelBufferDescriptor(
            buffer,
            Texture.Format.RGBA,
            Texture.Type.HALF
        )
        texture.setImage(engine, 0, descriptor)
        texture.generateMipmaps(engine)
        return texture
    }

    private fun evaluateSkyRadiance(
        dx: Float,
        dy: Float,
        dz: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        cloudNoise: Noise2D
    ): Triple<Float, Float, Float> {
        val up = dy.coerceIn(0f, 1f)
        val sunDot = max(0f, dx * sx + dy * sy + dz * sz)

        // Zenith deep azure -> soft tropical horizon mist
        val horizonFactor = (1f - up).pow(2.4f)
        var r = lerp(0.11f, 0.72f, horizonFactor)
        var g = lerp(0.36f, 0.87f, horizonFactor)
        var b = lerp(0.86f, 0.97f, horizonFactor)

        // Below horizon: ocean bounce hue so reflections on waves look natural
        if (dy < 0f) {
            val down = (-dy).coerceIn(0f, 1f)
            r = lerp(r, 0.04f, down * 0.88f)
            g = lerp(g, 0.22f, down * 0.85f)
            b = lerp(b, 0.34f, down * 0.82f)
        } else {
            // Soft trade-wind cumulus wisps in upper sky
            val projScale = 1.6f / (dy + 0.18f)
            val cx = dx * projScale
            val cz = dz * projScale
            val n = cloudNoise.fbm(cx * 0.7f, cz * 0.7f, octaves = 4) * 0.5f + 0.5f
            val cloudMask = smoothstep(0.55f, 0.82f, n) * smoothstep(0.05f, 0.28f, dy) * 0.55f
            r = lerp(r, 1.05f, cloudMask)
            g = lerp(g, 1.06f, cloudMask)
            b = lerp(b, 1.08f, cloudMask)
        }

        // Solar atmospheric scattering & crisp HDR sun disc
        val mieGlow = sunDot.pow(10f) * 0.45f
        val sunCore = exp(-((1f - sunDot) * 900f)) * 9.5f
        r += mieGlow * 1.15f + sunCore * 1.1f
        g += mieGlow * 0.98f + sunCore * 1.02f
        b += mieGlow * 0.75f + sunCore * 0.88f

        return Triple(r, g, b)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * IEEE-754 single-precision float to binary16 half-float bits (compatible with API 24+).
     */
    private fun floatToHalfBits(value: Float): Short {
        val fbits = java.lang.Float.floatToIntBits(value)
        val sign = (fbits ushr 16) and 0x8000
        var valBits = (fbits and 0x7fffffff) + 0x1000
        if (valBits >= 0x47800000) {
            return if ((fbits and 0x7fffffff) >= 0x47800000) {
                if (valBits < 0x7f800000) (sign or 0x7c00).toShort()
                else (sign or 0x7c00 or ((fbits and 0x007fffff) ushr 13)).toShort()
            } else {
                (sign or 0x7bff).toShort()
            }
        }
        if (valBits >= 0x38800000) {
            return (sign or ((valBits - 0x38000000) ushr 13)).toShort()
        }
        if (valBits < 0x33000000) {
            return sign.toShort()
        }
        valBits = (fbits and 0x7fffffff) ushr 23
        return (sign or (((fbits and 0x7fffff) or 0x800000) + (0x800000 ushr (valBits - 102)) ushr (126 - valBits))).toShort()
    }
}
