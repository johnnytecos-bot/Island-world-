package com.islandworld.terrain

import com.google.android.filament.Engine
import com.google.android.filament.Texture
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedural island heightfield and surface query API.
 * Exposes exact height, normal, slope, and coastal depth queries so both
 * Stage 1 rendering/camera collision and future Stage 2+ object placement stay decoupled.
 */
class TerrainHeightMap(val config: TerrainConfig = TerrainConfig()) {

    enum class SurfaceZone {
        DEEP_SEABED,
        SHALLOW_WATER,
        BEACH_SAND,
        COASTAL_GRASS,
        UPLAND_TERRAIN
    }

    private val res = config.gridResolution
    private val sampleCount = res + 1
    private val heights = FloatArray(sampleCount * sampleCount)
    private val cellSize = (config.domainHalfExtent * 2f) / res

    private val warpNoise = Noise2D(config.seed)
    private val shapeNoise = Noise2D(config.seed + 137L)
    private val hillNoise = Noise2D(config.seed + 733L)
    private val detailNoise = Noise2D(config.seed + 2029L)

    init {
        bakeGrid()
    }

    private fun bakeGrid() {
        val half = config.domainHalfExtent
        for (gz in 0..res) {
            val z = -half + gz * cellSize
            for (gx in 0..res) {
                val x = -half + gx * cellSize
                heights[gz * sampleCount + gx] = evaluateProceduralHeight(x, z)
            }
        }
    }

    /**
     * Computes an organic, asymmetrical tropical island silhouette with a curved sandy bay,
     * an eastern headland, gentle coastal shelves, and rolling interior hills.
     */
    private fun evaluateProceduralHeight(x: Float, z: Float): Float {
        // Domain warping breaks geometric symmetry into natural coves & capes
        val wx = warpNoise.fbm(x * 0.015f + 4.1f, z * 0.015f - 2.3f, octaves = 3) * 16.5f
        val wz = warpNoise.fbm(x * 0.015f - 7.4f, z * 0.015f + 5.9f, octaves = 3) * 16.5f
        val px = x + wx
        val pz = z + wz

        // Rotate primary island axis ~22 degrees for natural diagonal framing
        val angle = 0.38f
        val cosA = cos(angle)
        val sinA = sin(angle)
        val rx = px * cosA - pz * sinA
        val rz = px * sinA + pz * cosA

        // Primary island oval + secondary eastern headland lobe
        val mainDist = sqrt((rx / 56f) * (rx / 56f) + (rz / 41f) * (rz / 41f))
        val lobeDx = (px - 34f) / 28f
        val lobeDz = (pz - 7f) / 22f
        val lobeDist = sqrt(lobeDx * lobeDx + lobeDz * lobeDz)

        // Smooth union of main island and eastern headland
        val combinedDist = smoothMin(mainDist, lobeDist, 0.22f)

        // Carve a gentle sheltered sandy cove on the south-west shore
        val coveDx = (x + 17f) / 21f
        val coveDz = (z - 27f) / 18f
        val coveCarve = exp(-(coveDx * coveDx + coveDz * coveDz)) * 0.30f

        // Irregular shoreline perimeter modulation
        val coastJitter = shapeNoise.fbm(px * 0.028f + 1.7f, pz * 0.028f - 3.1f, octaves = 4) * 0.24f

        // Radial coordinate: < 1.0 is land, ~1.0 is shoreline, > 1.0 is submerged shelf/seabed
        val r = combinedDist + coveCarve + coastJitter

        // Guarantee submerged seabed around domain boundary (zero floating edges or gaps)
        val edgeDist = max(kotlin.math.abs(x), kotlin.math.abs(z)) / config.domainHalfExtent
        val edgeSink = smoothstep(0.78f, 0.98f, edgeDist) * 3.5f

        val signed = r - 1.0f

        return if (signed <= 0f) {
            // Land side: smooth beach berm -> gently rolling verdant interior hills
            val inland = (-signed).coerceIn(0f, 1.5f)
            val beachRamp = smoothstep(0f, 0.18f, inland) * 2.1f
            val hillEnvelope = smoothstep(0.10f, 0.72f, inland)

            val rollingHills = (hillNoise.fbm(px * 0.022f, pz * 0.022f, octaves = 4) * 0.5f + 0.5f)
            val ridgeAccent = hillNoise.ridgedFbm(px * 0.017f + 3.2f, pz * 0.017f - 1.4f, octaves = 3)
            val microUndulation = detailNoise.fbm(x * 0.055f, z * 0.055f, octaves = 2) * 0.55f

            // Primary central-west ridge + eastern knoll
            val peakMain = exp(-(((x + 9f) * (x + 9f)) / 920f + ((z + 4f) * (z + 4f)) / 720f))
            val peakEast = exp(-(((x - 28f) * (x - 28f)) / 420f + ((z - 6f) * (z - 6f)) / 360f)) * 0.62f

            val hillHeight = (peakMain + peakEast) * (7.2f + rollingHills * 6.8f + ridgeAccent * 2.6f)
            val baseHeight = beachRamp + hillEnvelope * (2.0f + hillHeight + microUndulation)
            (baseHeight - edgeSink).coerceAtMost(config.maxLandElevation)
        } else {
            // Underwater side: gentle shallow coral shelf -> deeper ocean floor
            val offshore = signed + edgeSink * 0.15f
            val shallowShelf = smoothstep(0f, 0.34f, offshore) * -3.1f
            val deepSlope = smoothstep(0.24f, 0.95f, offshore) * (config.seabedDepth + 3.1f)
            val seabedRipple = detailNoise.fbm(x * 0.04f, z * 0.04f, octaves = 2) * 0.25f *
                smoothstep(0.05f, 0.3f, offshore)
            (shallowShelf + deepSlope + seabedRipple).coerceAtLeast(config.seabedDepth)
        }
    }

    /**
     * Fast bilinear height query at any world (x, z) coordinate.
     */
    fun getHeightAt(x: Float, z: Float): Float {
        val half = config.domainHalfExtent
        if (x <= -half || x >= half || z <= -half || z >= half) {
            return config.seabedDepth
        }
        val fx = ((x + half) / cellSize).coerceIn(0f, res.toFloat() - 0.0001f)
        val fz = ((z + half) / cellSize).coerceIn(0f, res.toFloat() - 0.0001f)

        val ix = fx.toInt()
        val iz = fz.toInt()
        val tx = fx - ix
        val tz = fz - iz

        val h00 = heights[iz * sampleCount + ix]
        val h10 = heights[iz * sampleCount + ix + 1]
        val h01 = heights[(iz + 1) * sampleCount + ix]
        val h11 = heights[(iz + 1) * sampleCount + ix + 1]

        val hx0 = h00 + (h10 - h00) * tx
        val hx1 = h01 + (h11 - h01) * tx
        return hx0 + (hx1 - hx0) * tz
    }

    fun getNormalAt(x: Float, z: Float, outNormal: FloatArray) {
        val eps = cellSize * 0.75f
        val hL = getHeightAt(x - eps, z)
        val hR = getHeightAt(x + eps, z)
        val hD = getHeightAt(x, z - eps)
        val hU = getHeightAt(x, z + eps)

        val nx = hL - hR
        val ny = 2f * eps
        val nz = hD - hU
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
        outNormal[0] = nx / len
        outNormal[1] = ny / len
        outNormal[2] = nz / len
    }

    fun getSlopeAt(x: Float, z: Float): Float {
        val n = FloatArray(3)
        getNormalAt(x, z, n)
        return (1f - n[1]).coerceIn(0f, 1f)
    }

    fun getSurfaceZoneAt(x: Float, z: Float): SurfaceZone {
        val h = getHeightAt(x, z) - config.seaLevel
        return when {
            h < -3.0f -> SurfaceZone.DEEP_SEABED
            h < 0.0f -> SurfaceZone.SHALLOW_WATER
            h < 2.2f -> SurfaceZone.BEACH_SAND
            h < 6.0f -> SurfaceZone.COASTAL_GRASS
            else -> SurfaceZone.UPLAND_TERRAIN
        }
    }

    fun isOnLand(x: Float, z: Float): Boolean = getHeightAt(x, z) > config.seaLevel + 0.05f

    /**
     * Generates a compact 256x256 RGBA8 coastal depth lookup texture covering the island domain
     * for smooth shallow-water color transitions and shoreline foam in OceanWater material.
     */
    fun createCoastalDepthTexture(engine: Engine, size: Int = 256): Texture {
        val buffer = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
        val half = config.domainHalfExtent
        val step = (half * 2f) / (size - 1)
        val maxTrackedDepth = 12.0f

        for (py in 0 until size) {
            val z = -half + py * step
            for (px in 0 until size) {
                val x = -half + px * step
                val h = getHeightAt(x, z)
                val waterDepth = max(0f, config.seaLevel - h)
                val depth01 = (waterDepth / maxTrackedDepth).coerceIn(0f, 1f)
                val shoreBand = exp(-(waterDepth * waterDepth) / 1.1f).coerceIn(0f, 1f)
                val seabedLight = (1f - (waterDepth / 5.5f).coerceIn(0f, 1f))

                // Fade domain mask cleanly to 0 near texture borders so outside ocean blends seamlessly
                val edgeX = min(px, size - 1 - px) / 10f
                val edgeY = min(py, size - 1 - py) / 10f
                val borderAlpha = min(edgeX, edgeY).coerceIn(0f, 1f)

                buffer.put((depth01 * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((shoreBand * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((seabedLight * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((borderAlpha * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
            }
        }
        buffer.flip()

        val texture = Texture.Builder()
            .width(size)
            .height(size)
            .levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA8)
            .build(engine)

        val descriptor = Texture.PixelBufferDescriptor(
            buffer,
            Texture.Format.RGBA,
            Texture.Type.UBYTE
        )
        texture.setImage(engine, 0, descriptor)
        return texture
    }

    private fun smoothMin(a: Float, b: Float, k: Float): Float {
        val h = (k - kotlin.math.abs(a - b)).coerceAtLeast(0f) / k
        return min(a, b) - h * h * k * 0.25f
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
