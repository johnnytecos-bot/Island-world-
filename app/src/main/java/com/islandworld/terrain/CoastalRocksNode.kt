package com.islandworld.terrain

import com.google.android.filament.Engine
import com.google.android.filament.Entity
import com.google.android.filament.EntityManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene

/**
 * Encapsulates Stage 1 natural coastal rock formations placed around the island shoreline
 * in a single batched renderable for optimal mobile GPU performance.
 */
class CoastalRocksNode(
    private val engine: Engine,
    private val scene: Scene,
    material: Material,
    heightMap: TerrainHeightMap
) {
    @Entity
    val renderableEntity: Int = EntityManager.get().create()

    private val materialInstance: MaterialInstance = material.createInstance()
    private val mesh = CoastalRockMeshGenerator.generate(engine, heightMap)

    init {
        materialInstance.setParameter("seaLevel", heightMap.config.seaLevel)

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
    }
}
