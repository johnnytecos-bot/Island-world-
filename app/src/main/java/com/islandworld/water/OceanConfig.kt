package com.islandworld.water

/**
 * Configuration parameters for Stage 1 tropical ocean rendering.
 */
data class OceanConfig(
    val seaLevel: Float = 0.0f,
    val oceanRadius: Float = 860f,
    val radialRings: Int = 64,
    val angularSegments: Int = 96,
    val waveHeightScale: Float = 0.22f
)
