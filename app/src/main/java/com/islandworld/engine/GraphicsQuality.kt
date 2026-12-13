package com.islandworld.engine

/**
 * Graphics quality presets tuned for mobile GPUs (defaulting to BALANCED for TECNO Spark 20).
 */
enum class GraphicsQuality(val displayLabel: String) {
    PERFORMANCE("Performance"),
    BALANCED("Balanced"),
    HIGH("High");

    fun next(): GraphicsQuality = when (this) {
        PERFORMANCE -> BALANCED
        BALANCED -> HIGH
        HIGH -> PERFORMANCE
    }
}
