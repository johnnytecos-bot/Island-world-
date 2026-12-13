package com.islandworld.water

import com.google.android.filament.Engine
import com.google.android.filament.Entity
import com.google.android.filament.EntityManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.islandworld.terrain.Noise2D
import com.islandworld.terrain.TerrainHeightMap
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encapsulates the animated tropical ocean renderable, coastal depth map,
 * ripple/foam detail map, and per-frame wave animation updates.
 */
class OceanWaterNode(
    private val engine: Engine,
    private val scene: Scene,
    material: Material,
    heightMap: TerrainHeightMap,
    val config: OceanConfig = OceanConfig(seaLevel = heightMap.config.seaLevel)
) {
    @Entity
    val renderableEntity: Int = EntityManager.get().create()

    private val materialInstance: MaterialInstance = material.createInstance()
    private val depthTexture: Texture = heightMap.createCoastalDepthTexture(engine, 256)
    private val rippleFoamTexture: Texture = createWaterDetailTexture(engine, 256)
    private val mesh = OceanMeshGenerator.generate(engine, config, heightMap)

    init {
        val depthSampler = TextureSampler(
            TextureSampler.MinFilter.LINEAR,
            TextureSampler.MagFilter.LINEAR,
            TextureSampler.WrapMode.CLAMP_TO_EDGE
        )
        val rippleSampler = TextureSampler(
            TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
            TextureSampler.MagFilter.LINEAR,
            TextureSampler.WrapMode.REPEAT
        )

        materialInstance.setParameter("depthMap", depthTexture, depthSampler)
        materialInstance.setParameter("normalDetailMap", rippleFoamTexture, rippleSampler)
        materialInstance.setParameter("time", 0f)
        materialInstance.setParameter("seaLevel", config.seaLevel)
        materialInstance.setParameter("waveHeightScale", config.waveHeightScale)

        RenderableManager.Builder(1)
            .boundingBox(mesh.boundingBox)
            .geometry(
                0,
                RenderableManager.PrimitiveType.TRIANGLES,
                mesh.vertexBuffer,
                mesh.indexBuffer,
                0,
                mesh.indexCount
            )
            .material(0, materialInstance)
            .castShadows(false)
            .receiveShadows(true)
            .priority(5)
            .build(engine, renderableEntity)

        scene.addEntity(renderableEntity)
    }

    fun update(elapsedSeconds: Float) {
        materialInstance.setParameter("time", elapsedSeconds)
    }

    fun destroy() {
        scene.remove(renderableEntity)
        engine.destroyEntity(renderableEntity)
        EntityManager.get().destroy(renderableEntity)
        engine.destroyVertexBuffer(mesh.vertexBuffer)
        engine.destroyIndexBuffer(mesh.indexBuffer)
        engine.destroyMaterialInstance(materialInstance)
        engine.destroyTexture(depthTexture)
        engine.destroyTexture(rippleFoamTexture)
    }

    /**
     * Generates a seamless 256x256 RGBA8 water ripple derivative & cellular foam map.
     * R/G = water micro-wave normal X/Y, B = cellular foam pattern, A = specular sparkle.
     */
    private fun createWaterDetailTexture(engine: Engine, size: Int): Texture {
        val heights = FloatArray(size * size)
        val waveNoise = Noise2D(5521L)
        val foamNoise = Noise2D(8837L)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val h = tileableFbm(waveNoise, u, v, 8f, octaves = 3)
                heights[y * size + x] = h
            }
        }

        val buffer = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
        for (y in 0 until size) {
            val v = y.toFloat() / size
            val yPrev = (y - 1 + size) % size
            val yNext = (y + 1) % size
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val xPrev = (x - 1 + size) % size
                val xNext = (x + 1) % size

                val dhx = (heights[y * size + xNext] - heights[y * size + xPrev]) * 3.5f
                val dhy = (heights[yNext * size + x] - heights[yPrev * size + x]) * 3.5f
                val nx = (dhx * 0.5f + 0.5f).coerceIn(0f, 1f)
                val ny = (dhy * 0.5f + 0.5f).coerceIn(0f, 1f)

                val foam = tileableFbm(foamNoise, u, v, 10f, octaves = 3)
                val sparkle = heights[y * size + x]

                buffer.put((nx * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((ny * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((foam * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((sparkle * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
            }
        }
        buffer.flip()

        val texture = Texture.Builder()
            .width(size)
            .height(size)
            .levels(0xff)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA8)
            .usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE)
            .build(engine)

        val descriptor = Texture.PixelBufferDescriptor(
            buffer,
            Texture.Format.RGBA,
            Texture.Type.UBYTE
        )
        texture.setImage(engine, 0, descriptor)
        texture.generateMipmaps(engine)
        return texture
    }

    private fun tileableFbm(noise: Noise2D, u: Float, v: Float, period: Float, octaves: Int): Float {
        val x = u * period
        val y = v * period
        val a = noise.fbm(x, y, octaves)
        val b = noise.fbm(x - period, y, octaves)
        val c = noise.fbm(x, y - period, octaves)
        val d = noise.fbm(x - period, y - period, octaves)
        val ab = a * (1f - u) + b * u
        val cd = c * (1f - u) + d * u
        return ((ab * (1f - v) + cd * v) * 0.5f + 0.5f).coerceIn(0f, 1f)
    }
}
