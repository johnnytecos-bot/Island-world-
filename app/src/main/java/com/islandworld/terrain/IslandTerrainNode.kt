package com.islandworld.terrain

import com.google.android.filament.Engine
import com.google.android.filament.Entity
import com.google.android.filament.EntityManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encapsulates the Stage 1 tropical island terrain entity, procedural detail texture,
 * Filament renderable, and clean resource disposal.
 */
class IslandTerrainNode(
    private val engine: Engine,
    private val scene: Scene,
    material: Material,
    val heightMap: TerrainHeightMap
) {
    @Entity
    val renderableEntity: Int = EntityManager.get().create()

    private val materialInstance: MaterialInstance = material.createInstance()
    private val detailTexture: Texture = createProceduralDetailTexture(engine, 256)
    private val mesh = IslandTerrainMeshGenerator.generate(engine, heightMap)

    init {
        val sampler = TextureSampler(
            TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
            TextureSampler.MagFilter.LINEAR,
            TextureSampler.WrapMode.REPEAT
        )
        materialInstance.setParameter("detailMap", detailTexture, sampler)
        materialInstance.setParameter("seaLevel", heightMap.config.seaLevel)
        materialInstance.setParameter("detailScale", heightMap.config.detailTextureRepeat)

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
            .castShadows(true)
            .receiveShadows(true)
            .build(engine, renderableEntity)

        scene.addEntity(renderableEntity)
    }

    fun destroy() {
        scene.remove(renderableEntity)
        engine.destroyEntity(renderableEntity)
        EntityManager.get().destroy(renderableEntity)
        engine.destroyVertexBuffer(mesh.vertexBuffer)
        engine.destroyIndexBuffer(mesh.indexBuffer)
        engine.destroyMaterialInstance(materialInstance)
        engine.destroyTexture(detailTexture)
    }

    /**
     * Builds a seamless tileable 256x256 RGBA8 noise map for sand grains, grass patches,
     * and micro-normal variation without inflating APK size or GPU memory.
     */
    private fun createProceduralDetailTexture(engine: Engine, size: Int): Texture {
        val buffer = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
        val n1 = Noise2D(9101L)
        val n2 = Noise2D(3319L)
        val n3 = Noise2D(7717L)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size

                val grain = tileableFbm(n1, u, v, 14f, octaves = 2)
                val grass = tileableFbm(n2, u, v, 6f, octaves = 3)
                val macro = tileableFbm(n3, u, v, 3f, octaves = 3)
                val ripple = tileableFbm(n1, u + 0.37f, v + 0.19f, 9f, octaves = 2)

                buffer.put((grain * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((grass * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((macro * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buffer.put((ripple * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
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

    /**
     * Toroidal seamless sampling via 2D period blending so textures tile with zero visible seams.
     */
    private fun tileableFbm(noise: Noise2D, u: Float, v: Float, period: Float, octaves: Int): Float {
        val x = u * period
        val y = v * period
        val a = noise.fbm(x, y, octaves)
        val b = noise.fbm(x - period, y, octaves)
        val c = noise.fbm(x, y - period, octaves)
        val d = noise.fbm(x - period, y - period, octaves)
        val wx = u
        val wy = v
        val ab = a * (1f - wx) + b * wx
        val cd = c * (1f - wx) + d * wx
        return ((ab * (1f - wy) + cd * wy) * 0.5f + 0.5f).coerceIn(0f, 1f)
    }
}
