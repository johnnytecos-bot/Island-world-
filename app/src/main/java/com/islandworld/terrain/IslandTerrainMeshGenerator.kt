package com.islandworld.terrain

import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MathUtils
import com.google.android.filament.VertexBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Generates an indexed, tangent-framed Filament terrain mesh from TerrainHeightMap.
 */
object IslandTerrainMeshGenerator {

    data class TerrainMesh(
        val vertexBuffer: VertexBuffer,
        val indexBuffer: IndexBuffer,
        val boundingBox: Box,
        val indexCount: Int
    )

    // Interleaved layout:
    // POSITION (3 floats) + TANGENTS (4 floats) + UV0 (2 floats) + COLOR (4 floats) = 13 floats = 52 bytes
    private const val FLOATS_PER_VERTEX = 13
    private const val VERTEX_STRIDE_BYTES = FLOATS_PER_VERTEX * 4

    fun generate(engine: Engine, heightMap: TerrainHeightMap): TerrainMesh {
        val cfg = heightMap.config
        val res = cfg.gridResolution
        val cols = res + 1
        val vertexCount = cols * cols
        val indexCount = res * res * 6

        val vertexBufferData = ByteBuffer
            .allocateDirect(vertexCount * VERTEX_STRIDE_BYTES)
            .order(ByteOrder.nativeOrder())

        val half = cfg.domainHalfExtent
        val step = (half * 2f) / res
        val normal = FloatArray(3)
        val tangentQuat = FloatArray(4)

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY

        for (gz in 0..res) {
            val z = -half + gz * step
            for (gx in 0..res) {
                val x = -half + gx * step
                val y = heightMap.getHeightAt(x, z)
                minY = min(minY, y)
                maxY = max(maxY, y)

                heightMap.getNormalAt(x, z, normal)
                val nx = normal[0]
                val ny = normal[1]
                val nz = normal[2]

                // Compute orthonormal tangent & bitangent aligned with +X / +Z
                var tx = 1f - nx * nx
                var ty = -nx * ny
                var tz = -nx * nz
                val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
                tx /= tLen
                ty /= tLen
                tz /= tLen

                // Bitangent = N x T (right-handed TBN)
                val bx = ny * tz - nz * ty
                val by = nz * tx - nx * tz
                val bz = nx * ty - ny * tx

                MathUtils.packTangentFrame(tx, ty, tz, bx, by, bz, nx, ny, nz, tangentQuat)

                val relY = y - cfg.seaLevel
                val slope = (1f - ny).coerceIn(0f, 1f)

                // Biome hints encoded in vertex COLOR:
                // R: beach-to-grass allowance, G: upland interior weight, B: rock slope hint, A: baked AO
                val grassAllow = smoothstep(1.1f, 2.7f, relY)
                val upland = smoothstep(3.5f, 11.0f, relY)
                val rockHint = smoothstep(0.28f, 0.65f, slope)

                // Local horizon concavity approximation for soft valley ambient occlusion
                val avgNeighbor = (
                    heightMap.getHeightAt(x - step * 2f, z) +
                        heightMap.getHeightAt(x + step * 2f, z) +
                        heightMap.getHeightAt(x, z - step * 2f) +
                        heightMap.getHeightAt(x, z + step * 2f)
                    ) * 0.25f
                val concavity = ((avgNeighbor - y) * 0.35f).coerceIn(-0.15f, 0.35f)
                val ao = (1f - concavity).coerceIn(0.62f, 1.0f)

                // Position
                vertexBufferData.putFloat(x)
                vertexBufferData.putFloat(y)
                vertexBufferData.putFloat(z)

                // Tangents quaternion
                vertexBufferData.putFloat(tangentQuat[0])
                vertexBufferData.putFloat(tangentQuat[1])
                vertexBufferData.putFloat(tangentQuat[2])
                vertexBufferData.putFloat(tangentQuat[3])

                // UV0 in world meters for seamless detail tiling
                vertexBufferData.putFloat(x)
                vertexBufferData.putFloat(z)

                // Vertex color attributes
                vertexBufferData.putFloat(grassAllow)
                vertexBufferData.putFloat(upland)
                vertexBufferData.putFloat(rockHint)
                vertexBufferData.putFloat(ao)
            }
        }
        vertexBufferData.flip()

        val vertexBuffer = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertexCount)
            .attribute(
                VertexBuffer.VertexAttribute.POSITION,
                0,
                VertexBuffer.AttributeType.FLOAT3,
                0,
                VERTEX_STRIDE_BYTES
            )
            .attribute(
                VertexBuffer.VertexAttribute.TANGENTS,
                0,
                VertexBuffer.AttributeType.FLOAT4,
                3 * 4,
                VERTEX_STRIDE_BYTES
            )
            .attribute(
                VertexBuffer.VertexAttribute.UV0,
                0,
                VertexBuffer.AttributeType.FLOAT2,
                7 * 4,
                VERTEX_STRIDE_BYTES
            )
            .attribute(
                VertexBuffer.VertexAttribute.COLOR,
                0,
                VertexBuffer.AttributeType.FLOAT4,
                9 * 4,
                VERTEX_STRIDE_BYTES
            )
            .build(engine)

        vertexBuffer.setBufferAt(engine, 0, vertexBufferData)

        // Generate triangle indices (USHORT supports up to 65,535 vertices; 121x121 = 14,641)
        val indexData = ByteBuffer
            .allocateDirect(indexCount * 2)
            .order(ByteOrder.nativeOrder())

        for (gz in 0 until res) {
            val row0 = gz * cols
            val row1 = (gz + 1) * cols
            for (gx in 0 until res) {
                val i00 = (row0 + gx).toShort()
                val i10 = (row0 + gx + 1).toShort()
                val i01 = (row1 + gx).toShort()
                val i11 = (row1 + gx + 1).toShort()

                // Counter-clockwise winding facing +Y
                indexData.putShort(i00)
                indexData.putShort(i01)
                indexData.putShort(i10)

                indexData.putShort(i10)
                indexData.putShort(i01)
                indexData.putShort(i11)
            }
        }
        indexData.flip()

        val indexBuffer = IndexBuffer.Builder()
            .indexCount(indexCount)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, indexData)

        val centerY = (minY + maxY) * 0.5f
        val halfY = max(0.5f, (maxY - minY) * 0.5f + 0.5f)
        val boundingBox = Box(0f, centerY, 0f, half, halfY, half)

        return TerrainMesh(
            vertexBuffer = vertexBuffer,
            indexBuffer = indexBuffer,
            boundingBox = boundingBox,
            indexCount = indexCount
        )
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
