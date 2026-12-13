package com.islandworld.terrain

import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MathUtils
import com.google.android.filament.VertexBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates a single merged, tangent-framed Filament mesh for natural coastal rocks
 * placed along rocky headlands and sandy shoreline transitions using TerrainHeightMap.
 */
object CoastalRockMeshGenerator {

    data class RocksMesh(
        val vertexBuffer: VertexBuffer,
        val indexBuffer: IndexBuffer,
        val boundingBox: Box,
        val indexCount: Int
    )

    private data class RockPlacement(
        val x: Float,
        val y: Float,
        val z: Float,
        val radiusX: Float,
        val radiusY: Float,
        val radiusZ: Float,
        val yaw: Float,
        val seedOffset: Float
    )

    // Interleaved layout matching terrain:
    // POSITION (3) + TANGENTS (4) + UV0 (2) + COLOR (4) = 13 floats = 52 bytes
    private const val FLOATS_PER_VERTEX = 13
    private const val VERTEX_STRIDE_BYTES = FLOATS_PER_VERTEX * 4

    fun generate(engine: Engine, heightMap: TerrainHeightMap): RocksMesh {
        val placements = selectCoastalRockPlacements(heightMap)
        val baseMesh = buildSubdividedIcosphere(subdivisions = 2)
        val rockNoise = Noise2D(heightMap.config.seed + 5107L)

        val vertsPerRock = baseMesh.vertices.size
        val indicesPerRock = baseMesh.indices.size
        val totalVertices = vertsPerRock * placements.size
        val totalIndices = indicesPerRock * placements.size

        val vertexData = ByteBuffer
            .allocateDirect(totalVertices * VERTEX_STRIDE_BYTES)
            .order(ByteOrder.nativeOrder())

        val indexData = ByteBuffer
            .allocateDirect(totalIndices * 2)
            .order(ByteOrder.nativeOrder())

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        val worldPos = FloatArray(vertsPerRock * 3)
        val accumNormals = FloatArray(vertsPerRock * 3)
        val vertexColor = FloatArray(vertsPerRock * 4)
        val tangentQuat = FloatArray(4)

        placements.forEachIndexed { rockIndex, rock ->
            accumNormals.fill(0f)
            val cosYaw = cos(rock.yaw)
            val sinYaw = sin(rock.yaw)

            // 1. Sculpt deformed local -> world vertex positions
            for (v in 0 until vertsPerRock) {
                val base = baseMesh.vertices[v]
                val nx = base[0]
                val ny = base[1]
                val nz = base[2]

                // Layered mineral strata + faceted boulder shaping
                val nMacro = rockNoise.fbm(
                    nx * 1.9f + rock.seedOffset,
                    nz * 1.9f - rock.seedOffset * 0.7f,
                    octaves = 3
                )
                val nDetail = rockNoise.ridgedFbm(
                    nx * 3.4f - ny * 1.6f + rock.seedOffset * 1.3f,
                    nz * 3.4f + ny * 1.4f,
                    octaves = 2
                )
                val flattenTop = if (ny > 0.35f) 1f - (ny - 0.35f) * 0.28f else 1f
                val flattenBottom = if (ny < -0.15f) 0.65f else 1f
                val disp = (0.82f + nMacro * 0.24f + nDetail * 0.16f) * flattenTop * flattenBottom

                val lx = nx * rock.radiusX * disp
                val ly = ny * rock.radiusY * disp
                val lz = nz * rock.radiusZ * disp

                // Rotate around Y and translate to terrain anchor
                val wx = rock.x + (lx * cosYaw - lz * sinYaw)
                val wy = rock.y + ly
                val wz = rock.z + (lx * sinYaw + lz * cosYaw)

                val pOff = v * 3
                worldPos[pOff] = wx
                worldPos[pOff + 1] = wy
                worldPos[pOff + 2] = wz

                minX = min(minX, wx)
                minY = min(minY, wy)
                minZ = min(minZ, wz)
                maxX = max(maxX, wx)
                maxY = max(maxY, wy)
                maxZ = max(maxZ, wz)

                val cOff = v * 4
                val warmth = (0.5f + nMacro * 0.45f).coerceIn(0f, 1f)
                val topExposure = ((ny + 0.2f) / 1.2f).coerceIn(0f, 1f)
                val crevice = nDetail.coerceIn(0f, 1f)
                val contactAo = (0.55f + ((ny + 0.55f) / 1.25f) * 0.45f).coerceIn(0.42f, 1.0f)
                vertexColor[cOff] = warmth
                vertexColor[cOff + 1] = topExposure
                vertexColor[cOff + 2] = crevice
                vertexColor[cOff + 3] = contactAo
            }

            // 2. Compute smooth-faceted vertex normals from sculpted triangles
            for (t in 0 until indicesPerRock step 3) {
                val i0 = baseMesh.indices[t]
                val i1 = baseMesh.indices[t + 1]
                val i2 = baseMesh.indices[t + 2]

                val p0 = i0 * 3
                val p1 = i1 * 3
                val p2 = i2 * 3

                val e1x = worldPos[p1] - worldPos[p0]
                val e1y = worldPos[p1 + 1] - worldPos[p0 + 1]
                val e1z = worldPos[p1 + 2] - worldPos[p0 + 2]

                val e2x = worldPos[p2] - worldPos[p0]
                val e2y = worldPos[p2 + 1] - worldPos[p0 + 1]
                val e2z = worldPos[p2 + 2] - worldPos[p0 + 2]

                val fnx = e1y * e2z - e1z * e2y
                val fny = e1z * e2x - e1x * e2z
                val fnz = e1x * e2y - e1y * e2x

                accumNormals[p0] += fnx
                accumNormals[p0 + 1] += fny
                accumNormals[p0 + 2] += fnz

                accumNormals[p1] += fnx
                accumNormals[p1 + 1] += fny
                accumNormals[p1 + 2] += fnz

                accumNormals[p2] += fnx
                accumNormals[p2 + 1] += fny
                accumNormals[p2 + 2] += fnz
            }

            // 3. Emit interleaved vertices and indices
            val baseVertexOffset = rockIndex * vertsPerRock
            for (v in 0 until vertsPerRock) {
                val pOff = v * 3
                val wx = worldPos[pOff]
                val wy = worldPos[pOff + 1]
                val wz = worldPos[pOff + 2]

                var nx = accumNormals[pOff]
                var ny = accumNormals[pOff + 1]
                var nz = accumNormals[pOff + 2]
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                nx /= nLen
                ny /= nLen
                nz /= nLen

                // Orthonormal tangent frame for Filament normal/lighting evaluation
                val upRefX = if (abs(ny) < 0.9f) 0f else 1f
                val upRefY = if (abs(ny) < 0.9f) 1f else 0f
                val upRefZ = 0f

                var tx = upRefY * nz - upRefZ * ny
                var ty = upRefZ * nx - upRefX * nz
                var tz = upRefX * ny - upRefY * nx
                val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
                tx /= tLen
                ty /= tLen
                tz /= tLen

                val bx = ny * tz - nz * ty
                val by = nz * tx - nx * tz
                val bz = nx * ty - ny * tx

                MathUtils.packTangentFrame(tx, ty, tz, bx, by, bz, nx, ny, nz, tangentQuat)

                val cOff = v * 4
                vertexData.putFloat(wx)
                vertexData.putFloat(wy)
                vertexData.putFloat(wz)

                vertexData.putFloat(tangentQuat[0])
                vertexData.putFloat(tangentQuat[1])
                vertexData.putFloat(tangentQuat[2])
                vertexData.putFloat(tangentQuat[3])

                vertexData.putFloat(wx * 0.25f)
                vertexData.putFloat(wz * 0.25f)

                vertexData.putFloat(vertexColor[cOff])
                vertexData.putFloat(vertexColor[cOff + 1])
                vertexData.putFloat(vertexColor[cOff + 2])
                vertexData.putFloat(vertexColor[cOff + 3])
            }

            for (t in 0 until indicesPerRock) {
                indexData.putShort((baseVertexOffset + baseMesh.indices[t]).toShort())
            }
        }

        vertexData.flip()
        indexData.flip()

        val vertexBuffer = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(totalVertices)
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

        val indexBuffer = IndexBuffer.Builder()
            .indexCount(totalIndices)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, indexData)

        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val hx = max(1f, (maxX - minX) * 0.5f + 0.5f)
        val hy = max(1f, (maxY - minY) * 0.5f + 0.5f)
        val hz = max(1f, (maxZ - minZ) * 0.5f + 0.5f)

        return RocksMesh(
            vertexBuffer = vertexBuffer,
            indexBuffer = indexBuffer,
            boundingBox = Box(cx, cy, cz, hx, hy, hz),
            indexCount = totalIndices
        )
    }

    /**
     * Scans the island coastline via TerrainHeightMap to anchor natural rock clusters
     * along rocky headlands, cove edges, and shallow tidal shelves.
     */
    private fun selectCoastalRockPlacements(heightMap: TerrainHeightMap): List<RockPlacement> {
        val sea = heightMap.config.seaLevel
        val targetAnglesDeg = floatArrayOf(14f, 22f, 88f, 146f, 205f, 212f, 274f, 326f, 333f)
        val placements = ArrayList<RockPlacement>(targetAnglesDeg.size)
        val jitterNoise = Noise2D(heightMap.config.seed + 3011L)

        for ((idx, deg) in targetAnglesDeg.withIndex()) {
            val rad = (deg * PI / 180.0).toFloat()
            val dirX = cos(rad)
            val dirZ = sin(rad)

            // Walk inward from offshore toward the shore to locate exact waterline / beach edge
            var chosenX = dirX * 48f
            var chosenZ = dirZ * 48f
            var chosenY = sea
            var found = false

            val targetElevation = when (idx % 3) {
                0 -> sea + 0.35f  // Tidal waterline boulder
                1 -> sea + 1.05f  // Upper beach outcrop
                else -> sea - 0.18f // Partially submerged reef rock
            }

            var dist = 86f
            while (dist >= 16f) {
                val x = dirX * dist
                val z = dirZ * dist
                val h = heightMap.getHeightAt(x, z)
                if (h >= targetElevation) {
                    chosenX = x
                    chosenZ = z
                    chosenY = h
                    found = true
                    break
                }
                dist -= 0.75f
            }

            if (!found) continue

            val variation = jitterNoise.sample(idx * 2.3f, deg * 0.1f) * 0.5f + 0.5f
            val baseScale = when (idx % 3) {
                0 -> 1.85f + variation * 1.15f
                1 -> 1.35f + variation * 0.90f
                else -> 2.15f + variation * 1.05f
            }
            val radiusX = baseScale * (0.95f + variation * 0.45f)
            val radiusY = baseScale * (0.52f + (1f - variation) * 0.34f)
            val radiusZ = baseScale * (0.85f + (1f - variation) * 0.40f)

            // Sink rock base cleanly into terrain so sloped beaches never expose bottom gaps
            val anchorY = chosenY + radiusY * 0.24f

            placements.add(
                RockPlacement(
                    x = chosenX,
                    y = anchorY,
                    z = chosenZ,
                    radiusX = radiusX,
                    radiusY = radiusY,
                    radiusZ = radiusZ,
                    yaw = rad + variation * 1.8f,
                    seedOffset = 1.7f + idx * 3.13f
                )
            )
        }

        return placements
    }

    private data class BasePolyhedron(
        val vertices: List<FloatArray>,
        val indices: IntArray
    )

    private fun buildSubdividedIcosphere(subdivisions: Int): BasePolyhedron {
        val phi = ((1.0 + sqrt(5.0)) * 0.5).toFloat()
        val verts = ArrayList<FloatArray>()

        fun addNorm(x: Float, y: Float, z: Float): Int {
            val len = sqrt(x * x + y * y + z * z)
            verts.add(floatArrayOf(x / len, y / len, z / len))
            return verts.size - 1
        }

        addNorm(-1f, phi, 0f); addNorm(1f, phi, 0f); addNorm(-1f, -phi, 0f); addNorm(1f, -phi, 0f)
        addNorm(0f, -1f, phi); addNorm(0f, 1f, phi); addNorm(0f, -1f, -phi); addNorm(0f, 1f, -phi)
        addNorm(phi, 0f, -1f); addNorm(phi, 0f, 1f); addNorm(-phi, 0f, -1f); addNorm(-phi, 0f, 1f)

        var faces = listOf(
            intArrayOf(0, 11, 5), intArrayOf(0, 5, 1), intArrayOf(0, 1, 7), intArrayOf(0, 7, 10), intArrayOf(0, 10, 11),
            intArrayOf(1, 5, 9), intArrayOf(5, 11, 4), intArrayOf(11, 10, 2), intArrayOf(10, 7, 6), intArrayOf(7, 1, 8),
            intArrayOf(3, 9, 4), intArrayOf(3, 4, 2), intArrayOf(3, 2, 6), intArrayOf(3, 6, 8), intArrayOf(3, 8, 9),
            intArrayOf(4, 9, 5), intArrayOf(2, 4, 11), intArrayOf(6, 2, 10), intArrayOf(8, 6, 7), intArrayOf(9, 8, 1)
        )

        val midpointCache = HashMap<Long, Int>()
        fun midpoint(i0: Int, i1: Int): Int {
            val a = min(i0, i1).toLong()
            val b = max(i0, i1).toLong()
            val key = (a shl 32) or b
            midpointCache[key]?.let { return it }
            val v0 = verts[i0]
            val v1 = verts[i1]
            val idx = addNorm((v0[0] + v1[0]) * 0.5f, (v0[1] + v1[1]) * 0.5f, (v0[2] + v1[2]) * 0.5f)
            midpointCache[key] = idx
            return idx
        }

        repeat(subdivisions) {
            val nextFaces = ArrayList<IntArray>(faces.size * 4)
            for (f in faces) {
                val a = midpoint(f[0], f[1])
                val b = midpoint(f[1], f[2])
                val c = midpoint(f[2], f[0])
                nextFaces.add(intArrayOf(f[0], a, c))
                nextFaces.add(intArrayOf(f[1], b, a))
                nextFaces.add(intArrayOf(f[2], c, b))
                nextFaces.add(intArrayOf(a, b, c))
            }
            faces = nextFaces
        }

        val indices = IntArray(faces.size * 3)
        var k = 0
        for (f in faces) {
            indices[k++] = f[0]
            indices[k++] = f[1]
            indices[k++] = f[2]
        }

        return BasePolyhedron(verts, indices)
    }
}
