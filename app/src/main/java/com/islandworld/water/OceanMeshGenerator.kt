package com.islandworld.water

import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MathUtils
import com.google.android.filament.VertexBuffer
import com.islandworld.terrain.TerrainHeightMap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Generates an adaptive radial ocean mesh: dense around the island coastline for
 * smooth shoreline interaction and swells, progressively coarser toward the horizon
 * to preserve mobile GPU frame rates on devices such as TECNO Spark 20.
 */
object OceanMeshGenerator {

    data class OceanMesh(
        val vertexBuffer: VertexBuffer,
        val indexBuffer: IndexBuffer,
        val boundingBox: Box,
        val indexCount: Int
    )

    // POSITION (3) + TANGENTS (4) + UV0 (2) + COLOR (4) = 13 floats = 52 bytes
    private const val FLOATS_PER_VERTEX = 13
    private const val VERTEX_STRIDE_BYTES = FLOATS_PER_VERTEX * 4

    fun generate(
        engine: Engine,
        config: OceanConfig,
        heightMap: TerrainHeightMap
    ): OceanMesh {
        val rings = config.radialRings
        val segs = config.angularSegments
        val vertexCount = 1 + rings * segs
        val indexCount = segs * 3 + (rings - 1) * segs * 6

        val vertexData = ByteBuffer
            .allocateDirect(vertexCount * VERTEX_STRIDE_BYTES)
            .order(ByteOrder.nativeOrder())

        val tangentQuat = FloatArray(4)
        // Right-handed horizontal TBN facing +Y
        MathUtils.packTangentFrame(
            1f, 0f, 0f,
            0f, 0f, 1f,
            0f, 1f, 0f,
            tangentQuat
        )

        val terrainHalf = heightMap.config.domainHalfExtent

        fun writeVertex(x: Float, z: Float, radiusRatio: Float) {
            val terrainH = heightMap.getHeightAt(x, z)
            val waterDepth = max(0f, config.seaLevel - terrainH)
            val approxDepth01 = (waterDepth / 12f).coerceIn(0f, 1f)

            val u = ((x + terrainHalf) / (terrainHalf * 2f)).coerceIn(0.002f, 0.998f)
            val v = ((z + terrainHalf) / (terrainHalf * 2f)).coerceIn(0.002f, 0.998f)

            val insideDomain = if (
                kotlin.math.abs(x) < terrainHalf && kotlin.math.abs(z) < terrainHalf
            ) 1f else 0f

            // Attenuate wave displacement smoothly near the outer horizon to prevent shimmering
            val waveMask = 1f - smoothstep(0.58f, 0.96f, radiusRatio)

            vertexData.putFloat(x)
            vertexData.putFloat(config.seaLevel)
            vertexData.putFloat(z)

            vertexData.putFloat(tangentQuat[0])
            vertexData.putFloat(tangentQuat[1])
            vertexData.putFloat(tangentQuat[2])
            vertexData.putFloat(tangentQuat[3])

            vertexData.putFloat(u)
            vertexData.putFloat(v)

            vertexData.putFloat(insideDomain)
            vertexData.putFloat(waveMask)
            vertexData.putFloat(approxDepth01)
            vertexData.putFloat(1f)
        }

        // Center vertex
        writeVertex(0f, 0f, 0f)

        // Adaptive non-linear radial rings (high density within 0..140m island zone)
        for (ring in 1..rings) {
            val t = ring.toFloat() / rings
            val r = config.oceanRadius * t.pow(2.15f)
            for (seg in 0 until segs) {
                val theta = (2.0 * PI * seg / segs).toFloat()
                val x = r * cos(theta)
                val z = r * sin(theta)
                writeVertex(x, z, t)
            }
        }
        vertexData.flip()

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

        vertexBuffer.setBufferAt(engine, 0, vertexData)

        val indexData = ByteBuffer
            .allocateDirect(indexCount * 2)
            .order(ByteOrder.nativeOrder())

        // Inner fan around center vertex (index 0), counter-clockwise facing +Y
        for (seg in 0 until segs) {
            val nextSeg = (seg + 1) % segs
            val i1 = (1 + seg).toShort()
            val i2 = (1 + nextSeg).toShort()
            indexData.putShort(0.toShort())
            indexData.putShort(i2)
            indexData.putShort(i1)
        }

        // Concentric radial quads
        for (ring in 1 until rings) {
            val ringStart = 1 + (ring - 1) * segs
            val nextRingStart = 1 + ring * segs
            for (seg in 0 until segs) {
                val nextSeg = (seg + 1) % segs
                val a0 = (ringStart + seg).toShort()
                val a1 = (ringStart + nextSeg).toShort()
                val b0 = (nextRingStart + seg).toShort()
                val b1 = (nextRingStart + nextSeg).toShort()

                indexData.putShort(a0)
                indexData.putShort(a1)
                indexData.putShort(b0)

                indexData.putShort(a1)
                indexData.putShort(b1)
                indexData.putShort(b0)
            }
        }
        indexData.flip()

        val indexBuffer = IndexBuffer.Builder()
            .indexCount(indexCount)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, indexData)

        val boundingBox = Box(
            0f,
            config.seaLevel,
            0f,
            config.oceanRadius,
            config.waveHeightScale + 1.0f,
            config.oceanRadius
        )

        return OceanMesh(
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
