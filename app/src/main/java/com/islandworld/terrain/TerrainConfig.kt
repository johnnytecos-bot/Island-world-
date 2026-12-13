package com.islandworld.terrain

/**
 * Modular configuration for Stage 1 procedural island generation.
 * Preserved for future stages (vegetation placement, props, roads).
 */
data class TerrainConfig(
    val seed: Long = 4219L,
    val domainHalfExtent: Float = 128f,
    val gridResolution: Int = 120,
    val seaLevel: Float = 0.0f,
    val maxLandElevation: Float = 15.8f,
    val seabedDepth: Float = -8.5f,
    val detailTextureRepeat: Float = 0.095f
)
