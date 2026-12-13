package com.islandworld.terrain

import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Deterministic 2D gradient noise & Fractal Brownian Motion (FBM) utilities.
 * Designed for procedural terrain generation and future Stage 2+ biome/prop placement.
 */
class Noise2D(seed: Long) {

    private val perm = IntArray(512)

    init {
        val base = IntArray(256) { it }
        var state = seed xor 0x5DEECE66DL
        for (i in 255 downTo 1) {
            state = state * 6364136223846793005L + 1442695040888963407L
            val j = ((state ushr 33) % (i + 1)).toInt().let { if (it < 0) it + i + 1 else it }
            val tmp = base[i]
            base[i] = base[j]
            base[j] = tmp
        }
        for (i in 0 until 512) {
            perm[i] = base[i and 255]
        }
    }

    fun sample(x: Float, y: Float): Float {
        val xi = floor(x.toDouble()).toInt()
        val yi = floor(y.toDouble()).toInt()
        val xf = x - xi
        val yf = y - yi

        val x0 = xi and 255
        val y0 = yi and 255

        val u = fade(xf)
        val v = fade(yf)

        val aa = perm[perm[x0] + y0]
        val ab = perm[perm[x0] + y0 + 1]
        val ba = perm[perm[x0 + 1] + y0]
        val bb = perm[perm[x0 + 1] + y0 + 1]

        val x1 = lerp(grad(aa, xf, yf), grad(ba, xf - 1f, yf), u)
        val x2 = lerp(grad(ab, xf, yf - 1f), grad(bb, xf - 1f, yf - 1f), u)
        return lerp(x1, x2, v)
    }

    fun fbm(
        x: Float,
        y: Float,
        octaves: Int = 4,
        lacunarity: Float = 2.02f,
        gain: Float = 0.5f
    ): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        for (i in 0 until octaves) {
            sum += amp * sample(x * freq, y * freq)
            norm += amp
            freq *= lacunarity
            amp *= gain
        }
        return if (norm > 0f) sum / norm else 0f
    }

    fun ridgedFbm(
        x: Float,
        y: Float,
        octaves: Int = 3,
        lacunarity: Float = 2.05f,
        gain: Float = 0.5f
    ): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        for (i in 0 until octaves) {
            val n = sample(x * freq, y * freq)
            val ridge = 1f - kotlin.math.abs(n)
            sum += amp * (ridge * ridge)
            norm += amp
            freq *= lacunarity
            amp *= gain
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun fade(t: Float): Float = t * t * t * (t * (t * 6f - 15f) + 10f)

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun grad(hash: Int, x: Float, y: Float): Float {
        return when (hash and 7) {
            0 -> x + y
            1 -> -x + y
            2 -> x - y
            3 -> -x - y
            4 -> x * INV_SQRT2
            5 -> -x * INV_SQRT2
            6 -> y * INV_SQRT2
            else -> -y * INV_SQRT2
        }
    }

    companion object {
        private val INV_SQRT2 = (1.0 / sqrt(2.0)).toFloat()
    }
}
