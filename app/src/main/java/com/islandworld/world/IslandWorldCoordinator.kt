package com.islandworld.world

import android.content.res.AssetManager
import com.google.android.filament.ColorGrading
import com.google.android.filament.Colors
import com.google.android.filament.Engine
import com.google.android.filament.Entity
import com.google.android.filament.EntityManager
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.Scene
import com.google.android.filament.View
import com.islandworld.engine.GraphicsQuality
import com.islandworld.materials.FilamentMaterialFactory
import com.islandworld.terrain.CoastalRocksNode
import com.islandworld.terrain.IslandTerrainNode
import com.islandworld.terrain.TerrainConfig
import com.islandworld.terrain.TerrainHeightMap
import com.islandworld.water.OceanConfig
import com.islandworld.water.OceanWaterNode

/**
 * Coordinates the Stage 1 3D tropical island scene:
 * - Sky environment & directional sunlight
 * - Procedural island landmass & shoreline
 * - Animated surrounding tropical ocean
 *
 * Modularly structured so future stages can attach vegetation, architecture,
 * and props via TerrainHeightMap surface queries without modifying core rendering.
 */
class IslandWorldCoordinator(
    private val engine: Engine,
    private val scene: Scene,
    private val view: View,
    assets: AssetManager
) {
    val heightMap: TerrainHeightMap = TerrainHeightMap(TerrainConfig())
    val oceanConfig: OceanConfig = OceanConfig(seaLevel = heightMap.config.seaLevel)

    private val materials: FilamentMaterialFactory.CompiledMaterials
    private val terrainMaterial: Material
    private val coastalRockMaterial: Material
    private val oceanMaterial: Material

    private val skyEnvironment: SkyEnvironmentNode
    private val terrainNode: IslandTerrainNode
    private val coastalRocksNode: CoastalRocksNode
    private val oceanNode: OceanWaterNode

    @Entity
    private val sunLightEntity: Int = EntityManager.get().create()

    private val colorGrading: ColorGrading

    // Warm late-morning tropical sun casting soft depth across hills and sandy coves
    private val sunDirection = floatArrayOf(-0.62f, -0.58f, 0.52f)

    private val sunShadowOptions = LightManager.ShadowOptions().apply {
        mapSize = 1024
        shadowCascades = 2
        setCascadeSplitPositions(0.28f, 0.55f, 0.85f)
        shadowFar = 260f
        constantBias = 0.002f
        normalBias = 0.8f
    }

    init {
        materials = FilamentMaterialFactory(assets, engine).buildAll()
        terrainMaterial = materials.terrainMaterial
        coastalRockMaterial = materials.coastalRockMaterial
        oceanMaterial = materials.oceanMaterial

        skyEnvironment = SkyEnvironmentNode(engine, sunDirection)
        scene.skybox = skyEnvironment.skybox
        scene.indirectLight = skyEnvironment.indirectLight

        setupDirectionalSun()

        terrainNode = IslandTerrainNode(engine, scene, terrainMaterial, heightMap)
        coastalRocksNode = CoastalRocksNode(engine, scene, coastalRockMaterial, heightMap)
        oceanNode = OceanWaterNode(engine, scene, oceanMaterial, heightMap, oceanConfig)

        colorGrading = ColorGrading.Builder()
            .toneMapping(ColorGrading.ToneMapping.ACES)
            .build(engine)
        view.colorGrading = colorGrading

        configureAtmosphericFog()
    }

    private fun setupDirectionalSun() {
        val (r, g, b) = Colors.cct(5_850f, null)

        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(r, g, b)
            .intensity(105_000f)
            .direction(sunDirection[0], sunDirection[1], sunDirection[2])
            .castShadows(true)
            .shadowOptions(sunShadowOptions)
            .build(engine, sunLightEntity)

        scene.addEntity(sunLightEntity)
    }

    private fun configureAtmosphericFog() {
        val fog = view.fogOptions.apply {
            enabled = true
            distance = 135f
            cutOffDistance = 1200f
            maximumOpacity = 0.78f
            height = oceanConfig.seaLevel
            heightFalloff = 0.035f
            density = 0.0024f
            color = floatArrayOf(0.62f, 0.80f, 0.94f)
            inScatteringStart = 120f
            inScatteringSize = 0.65f
            fogColorFromIbl = false
        }
        view.fogOptions = fog
    }

    fun applyQualityPreset(quality: GraphicsQuality) {
        val shadowMapSize = when (quality) {
            GraphicsQuality.PERFORMANCE -> 1024
            GraphicsQuality.BALANCED -> 1024
            GraphicsQuality.HIGH -> 2048
        }
        sunShadowOptions.mapSize = shadowMapSize
        val lightInstance = engine.lightManager.getInstance(sunLightEntity)
        if (lightInstance != 0) {
            engine.lightManager.setShadowOptions(lightInstance, sunShadowOptions)
        }
    }

    fun update(elapsedSeconds: Float) {
        oceanNode.update(elapsedSeconds)
    }

    fun destroy() {
        oceanNode.destroy()
        coastalRocksNode.destroy()
        terrainNode.destroy()
        skyEnvironment.destroy()

        scene.remove(sunLightEntity)
        engine.destroyEntity(sunLightEntity)
        EntityManager.get().destroy(sunLightEntity)

        engine.destroyColorGrading(colorGrading)
        engine.destroyMaterial(oceanMaterial)
        engine.destroyMaterial(coastalRockMaterial)
        engine.destroyMaterial(terrainMaterial)
    }
}
