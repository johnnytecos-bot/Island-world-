package com.islandworld.materials

import android.content.res.AssetManager
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.filamat.MaterialBuilder

/**
 * Compiles and manages Filament 1.81.2 PBR materials for Stage 1 (terrain & ocean)
 * using shader sources packaged under assets/shaders/.
 */
class FilamentMaterialFactory(
    private val assets: AssetManager,
    private val engine: Engine
) {
    data class CompiledMaterials(
        val terrainMaterial: Material,
        val coastalRockMaterial: Material,
        val oceanMaterial: Material
    )

    fun buildAll(): CompiledMaterials {
        MaterialBuilder.init()
        return try {
            val terrainMaterial = buildTerrainMaterial()
            val coastalRockMaterial = buildCoastalRockMaterial()
            val oceanMaterial = buildOceanMaterial()
            CompiledMaterials(
                terrainMaterial = terrainMaterial,
                coastalRockMaterial = coastalRockMaterial,
                oceanMaterial = oceanMaterial
            )
        } finally {
            MaterialBuilder.shutdown()
        }
    }

    private fun buildTerrainMaterial(): Material {
        val vertexSource = readAssetText("shaders/island_terrain.vert.glsl")
        val fragmentSource = readAssetText("shaders/island_terrain.frag.glsl")

        val targetApi = if (engine.backend == Engine.Backend.VULKAN) {
            MaterialBuilder.TargetApi.VULKAN
        } else {
            MaterialBuilder.TargetApi.OPENGL
        }

        val matPackage = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .targetApi(targetApi)
            .name("IslandTerrain")
            .shading(MaterialBuilder.Shading.LIT)
            .blending(MaterialBuilder.BlendingMode.OPAQUE)
            .specularAntiAliasing(true)
            .flipUV(false)
            .require(MaterialBuilder.VertexAttribute.UV0)
            .require(MaterialBuilder.VertexAttribute.COLOR)
            .variable(MaterialBuilder.Variable.CUSTOM0, "terrainInfo")
            .parameter(
                "detailMap",
                MaterialBuilder.SamplerType.SAMPLER_2D,
                MaterialBuilder.SamplerFormat.FLOAT,
                MaterialBuilder.ParameterPrecision.DEFAULT
            )
            .parameter("seaLevel", MaterialBuilder.UniformType.FLOAT)
            .parameter("detailScale", MaterialBuilder.UniformType.FLOAT)
            .materialVertex(vertexSource)
            .material(fragmentSource)
            .optimization(MaterialBuilder.Optimization.NONE)
            .build(engine)

        check(matPackage.isValid) { "Failed to compile IslandTerrain Filament material." }
        val buffer = matPackage.buffer
        return Material.Builder().payload(buffer, buffer.remaining()).build(engine)
    }

    private fun buildCoastalRockMaterial(): Material {
        val vertexSource = readAssetText("shaders/coastal_rock.vert.glsl")
        val fragmentSource = readAssetText("shaders/coastal_rock.frag.glsl")

        val targetApi = if (engine.backend == Engine.Backend.VULKAN) {
            MaterialBuilder.TargetApi.VULKAN
        } else {
            MaterialBuilder.TargetApi.OPENGL
        }

        val matPackage = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .targetApi(targetApi)
            .name("CoastalRock")
            .shading(MaterialBuilder.Shading.LIT)
            .blending(MaterialBuilder.BlendingMode.OPAQUE)
            .specularAntiAliasing(true)
            .flipUV(false)
            .require(MaterialBuilder.VertexAttribute.UV0)
            .require(MaterialBuilder.VertexAttribute.COLOR)
            .variable(MaterialBuilder.Variable.CUSTOM0, "rockInfo")
            .parameter("seaLevel", MaterialBuilder.UniformType.FLOAT)
            .materialVertex(vertexSource)
            .material(fragmentSource)
            .optimization(MaterialBuilder.Optimization.NONE)
            .build(engine)

        check(matPackage.isValid) { "Failed to compile CoastalRock Filament material." }
        val buffer = matPackage.buffer
        return Material.Builder().payload(buffer, buffer.remaining()).build(engine)
    }

    private fun buildOceanMaterial(): Material {
        val vertexSource = readAssetText("shaders/ocean_water.vert.glsl")
        val fragmentSource = readAssetText("shaders/ocean_water.frag.glsl")

        val targetApi = if (engine.backend == Engine.Backend.VULKAN) {
            MaterialBuilder.TargetApi.VULKAN
        } else {
            MaterialBuilder.TargetApi.OPENGL
        }

        val matPackage = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .targetApi(targetApi)
            .name("OceanWater")
            .shading(MaterialBuilder.Shading.LIT)
            .blending(MaterialBuilder.BlendingMode.TRANSPARENT)
            .transparencyMode(MaterialBuilder.TransparencyMode.DEFAULT)
            .specularAntiAliasing(true)
            .flipUV(false)
            .require(MaterialBuilder.VertexAttribute.UV0)
            .require(MaterialBuilder.VertexAttribute.COLOR)
            .variable(MaterialBuilder.Variable.CUSTOM0, "waterInfo")
            .parameter(
                "depthMap",
                MaterialBuilder.SamplerType.SAMPLER_2D,
                MaterialBuilder.SamplerFormat.FLOAT,
                MaterialBuilder.ParameterPrecision.HIGH
            )
            .parameter(
                "normalDetailMap",
                MaterialBuilder.SamplerType.SAMPLER_2D,
                MaterialBuilder.SamplerFormat.FLOAT,
                MaterialBuilder.ParameterPrecision.DEFAULT
            )
            .parameter("time", MaterialBuilder.UniformType.FLOAT)
            .parameter("seaLevel", MaterialBuilder.UniformType.FLOAT)
            .parameter("waveHeightScale", MaterialBuilder.UniformType.FLOAT)
            .materialVertex(vertexSource)
            .material(fragmentSource)
            .optimization(MaterialBuilder.Optimization.NONE)
            .build(engine)

        check(matPackage.isValid) { "Failed to compile OceanWater Filament material." }
        val buffer = matPackage.buffer
        return Material.Builder().payload(buffer, buffer.remaining()).build(engine)
    }

    private fun readAssetText(path: String): String {
        return assets.open(path).bufferedReader().use { it.readText() }
    }
}
