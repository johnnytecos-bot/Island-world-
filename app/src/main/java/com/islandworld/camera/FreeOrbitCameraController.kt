package com.islandworld.camera

import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.google.android.filament.Camera
import com.islandworld.terrain.TerrainHeightMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * Touch-based free orbital camera around the tropical island:
 * - 1 finger drag: rotate / orbit around focus point
 * - Pinch: zoom in and out
 * - 2 fingers drag: pan across the island plane
 *
 * Enforces smooth damping and prevents the camera from ever entering terrain or going underwater.
 */
class FreeOrbitCameraController(
    context: Context,
    private val heightMap: TerrainHeightMap,
    private val seaLevel: Float
) : View.OnTouchListener {

    private var targetYaw = DEFAULT_YAW
    private var targetPitch = DEFAULT_PITCH
    private var targetDistance = DEFAULT_DISTANCE
    private var targetFocusX = DEFAULT_FOCUS_X
    private var targetFocusZ = DEFAULT_FOCUS_Z

    private var currentYaw = DEFAULT_YAW
    private var currentPitch = DEFAULT_PITCH
    private var currentDistance = DEFAULT_DISTANCE
    private var currentFocusX = DEFAULT_FOCUS_X
    private var currentFocusZ = DEFAULT_FOCUS_Z

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastSingleX = 0f
    private var lastSingleY = 0f

    private var lastPanMidX = 0f
    private var lastPanMidY = 0f
    private var wasTwoFingerGesture = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val scaleFactor = detector.scaleFactor.coerceIn(0.75f, 1.35f)
                targetDistance = (targetDistance / scaleFactor).coerceIn(MIN_DISTANCE, MAX_DISTANCE)
                return true
            }
        }
    )

    fun resetToDefault() {
        targetYaw = DEFAULT_YAW
        targetPitch = DEFAULT_PITCH
        targetDistance = DEFAULT_DISTANCE
        targetFocusX = DEFAULT_FOCUS_X
        targetFocusZ = DEFAULT_FOCUS_Z
    }

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                lastSingleX = event.x
                lastSingleY = event.y
                wasTwoFingerGesture = false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    lastPanMidX = (event.getX(0) + event.getX(1)) * 0.5f
                    lastPanMidY = (event.getY(0) + event.getY(1)) * 0.5f
                    wasTwoFingerGesture = true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val midX = (event.getX(0) + event.getX(1)) * 0.5f
                    val midY = (event.getY(0) + event.getY(1)) * 0.5f
                    if (wasTwoFingerGesture) {
                        val dx = midX - lastPanMidX
                        val dy = midY - lastPanMidY
                        applyPan(dx, dy)
                    }
                    lastPanMidX = midX
                    lastPanMidY = midY
                    wasTwoFingerGesture = true
                } else if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    val index = event.findPointerIndex(activePointerId)
                    if (index != -1) {
                        val x = event.getX(index)
                        val y = event.getY(index)
                        if (!wasTwoFingerGesture) {
                            val dx = x - lastSingleX
                            val dy = y - lastSingleY
                            targetYaw -= dx * ORBIT_SENSITIVITY
                            targetPitch = (targetPitch + dy * ORBIT_SENSITIVITY)
                                .coerceIn(MIN_PITCH, MAX_PITCH)
                        }
                        lastSingleX = x
                        lastSingleY = y
                        wasTwoFingerGesture = false
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upIndex = event.actionIndex
                val upId = event.getPointerId(upIndex)
                val remainingIndex = if (upIndex == 0) 1 else 0
                if (event.pointerCount == 2 && remainingIndex < event.pointerCount) {
                    activePointerId = event.getPointerId(remainingIndex)
                    lastSingleX = event.getX(remainingIndex)
                    lastSingleY = event.getY(remainingIndex)
                } else if (upId == activePointerId) {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                wasTwoFingerGesture = false
            }
        }

        if (event.actionMasked == MotionEvent.ACTION_UP) {
            v.performClick()
        }
        return true
    }

    private fun applyPan(dx: Float, dy: Float) {
        // Scale pan speed gently with camera distance so close-up and aerial pans feel balanced
        val panScale = currentDistance * PAN_SENSITIVITY

        // Camera forward projected onto XZ plane
        val forwardX = -cos(currentYaw)
        val forwardZ = -sin(currentYaw)
        // Camera right on XZ plane (forward x up)
        val rightX = sin(currentYaw)
        val rightZ = -cos(currentYaw)

        val deltaX = (-rightX * dx + forwardX * dy) * panScale
        val deltaZ = (-rightZ * dx + forwardZ * dy) * panScale

        targetFocusX = (targetFocusX + deltaX).coerceIn(-MAX_PAN_RADIUS, MAX_PAN_RADIUS)
        targetFocusZ = (targetFocusZ + deltaZ).coerceIn(-MAX_PAN_RADIUS, MAX_PAN_RADIUS)
    }

    fun update(dtSeconds: Float, camera: Camera) {
        val alpha = 1f - exp(-SMOOTH_DAMPING * dtSeconds)

        currentYaw += (targetYaw - currentYaw) * alpha
        currentPitch += (targetPitch - currentPitch) * alpha
        currentDistance += (targetDistance - currentDistance) * alpha
        currentFocusX += (targetFocusX - currentFocusX) * alpha
        currentFocusZ += (targetFocusZ - currentFocusZ) * alpha

        val focusGroundY = heightMap.getHeightAt(currentFocusX, currentFocusZ)
        val focusY = max(seaLevel + 1.5f, focusGroundY * 0.45f + 1.5f)

        val cosPitch = cos(currentPitch)
        val horizDist = currentDistance * cosPitch
        val eyeX = currentFocusX + horizDist * cos(currentYaw)
        val eyeZ = currentFocusZ + horizDist * sin(currentYaw)
        var eyeY = focusY + currentDistance * sin(currentPitch)

        // Prevent camera from entering terrain or going underwater
        val terrainAtEye = heightMap.getHeightAt(eyeX, eyeZ)
        val terrainAhead = heightMap.getHeightAt(
            eyeX + (currentFocusX - eyeX) * 0.05f,
            eyeZ + (currentFocusZ - eyeZ) * 0.05f
        )
        val safeFloor = max(
            max(terrainAtEye, terrainAhead) + TERRAIN_CLEARANCE,
            seaLevel + WATER_CLEARANCE
        )

        if (eyeY < safeFloor) {
            eyeY = safeFloor
            // Prevent targetPitch from winding deep below the horizon
            val minAllowedTargetPitch = ((safeFloor - focusY) / currentDistance.coerceAtLeast(1f))
                .coerceIn(-0.5f, 0.9f)
            if (targetPitch < minAllowedTargetPitch) {
                targetPitch = minAllowedTargetPitch
            }
        }

        camera.lookAt(
            eyeX.toDouble(), eyeY.toDouble(), eyeZ.toDouble(),
            currentFocusX.toDouble(), focusY.toDouble(), currentFocusZ.toDouble(),
            0.0, 1.0, 0.0
        )
    }

    companion object {
        private const val DEFAULT_YAW = (0.72f)
        private const val DEFAULT_PITCH = (0.43f)
        private const val DEFAULT_DISTANCE = 114f
        private const val DEFAULT_FOCUS_X = 2f
        private const val DEFAULT_FOCUS_Z = 2f

        private const val MIN_DISTANCE = 20f
        private const val MAX_DISTANCE = 235f
        private const val MIN_PITCH = 0.06f
        private const val MAX_PITCH = (PI * 0.44).toFloat()

        private const val MAX_PAN_RADIUS = 92f
        private const val TERRAIN_CLEARANCE = 2.6f
        private const val WATER_CLEARANCE = 2.2f

        private const val ORBIT_SENSITIVITY = 0.0052f
        private const val PAN_SENSITIVITY = 0.00115f
        private const val SMOOTH_DAMPING = 10.5f
    }
}
