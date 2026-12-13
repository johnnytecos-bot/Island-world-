package com.islandworld.engine

import android.content.Context
import android.view.Surface
import android.view.SurfaceView
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.ChoreographerHelper
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.FilamentHelper
import com.google.android.filament.android.UiHelper
import com.google.android.filament.utils.Utils
import com.islandworld.camera.FreeOrbitCameraController
import com.islandworld.world.IslandWorldCoordinator

/**
 * Manages the Filament 1.81.2 Engine, SwapChain, Renderer, View, Surface lifecycle,
 * Choreographer pacing, and deterministic resource release.
 */
class FilamentEngineController(
    context: Context,
    private val surfaceView: SurfaceView
) {
    companion object {
        init {
            Utils.init()
        }
    }

    private val engine: Engine = createOpenGlEngineWithFallback()
    private val renderer: Renderer = engine.createRenderer()
    private val scene: Scene = engine.createScene()
    private val view: View = engine.createView()
    private val cameraEntity: Int = EntityManager.get().create()
    private val camera: Camera = engine.createCamera(cameraEntity)

    private val displayHelper = DisplayHelper(context)
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private val frameScheduler = FrameCallback()

    private var swapChain: SwapChain? = null
    private val worldCoordinator: IslandWorldCoordinator
    val cameraController: FreeOrbitCameraController

    private var currentQuality: GraphicsQuality = GraphicsQuality.BALANCED
    private var startTimeNanos: Long = 0L
    private var lastFrameNanos: Long = 0L
    private var isFrameLoopRunning: Boolean = false
    private var isDestroyed: Boolean = false

    init {
        view.camera = camera
        view.scene = scene

        // Sunny f/16 exposure rule matching directional sunlight intensity
        camera.setExposure(16.0f, 1.0f / 125.0f, 100.0f)

        worldCoordinator = IslandWorldCoordinator(engine, scene, view, context.assets)
        cameraController = FreeOrbitCameraController(
            context = context,
            heightMap = worldCoordinator.heightMap,
            seaLevel = worldCoordinator.oceanConfig.seaLevel
        )

        applyQuality(currentQuality)

        frameScheduler.setRenderer(renderer)

        uiHelper.renderCallback = SurfaceCallback()
        uiHelper.attachTo(surfaceView)
    }

    fun getQuality(): GraphicsQuality = currentQuality

    fun setQuality(quality: GraphicsQuality) {
        currentQuality = quality
        applyQuality(quality)
    }

    private fun applyQuality(preset: GraphicsQuality) {
        when (preset) {
            GraphicsQuality.PERFORMANCE -> {
                view.antiAliasing = View.AntiAliasing.FXAA
                view.shadowType = View.ShadowType.PCF
                view.dynamicResolutionOptions = view.dynamicResolutionOptions.apply {
                    enabled = true
                    minScale = 0.72f
                    maxScale = 0.92f
                    quality = View.QualityLevel.LOW
                }
                view.ambientOcclusionOptions = view.ambientOcclusionOptions.apply {
                    enabled = false
                }
                setMsaaSafely(enabled = false, samples = 1)
            }

            GraphicsQuality.BALANCED -> {
                view.antiAliasing = View.AntiAliasing.FXAA
                view.shadowType = View.ShadowType.PCF
                view.dynamicResolutionOptions = view.dynamicResolutionOptions.apply {
                    enabled = true
                    minScale = 0.82f
                    maxScale = 1.0f
                    quality = View.QualityLevel.MEDIUM
                }
                view.ambientOcclusionOptions = view.ambientOcclusionOptions.apply {
                    enabled = false
                }
                setMsaaSafely(enabled = false, samples = 1)
            }

            GraphicsQuality.HIGH -> {
                view.antiAliasing = View.AntiAliasing.FXAA
                view.shadowType = View.ShadowType.PCF
                view.dynamicResolutionOptions = view.dynamicResolutionOptions.apply {
                    enabled = false
                    minScale = 1.0f
                    maxScale = 1.0f
                    quality = View.QualityLevel.HIGH
                }
                try {
                    view.ambientOcclusionOptions = view.ambientOcclusionOptions.apply {
                        enabled = true
                        radius = 0.6f
                        power = 0.85f
                    }
                } catch (_: Throwable) {
                    view.ambientOcclusionOptions = view.ambientOcclusionOptions.apply {
                        enabled = false
                    }
                }
                setMsaaSafely(enabled = true, samples = 2)
            }
        }
        worldCoordinator.applyQualityPreset(preset)
    }

    private fun setMsaaSafely(enabled: Boolean, samples: Int) {
        try {
            view.multiSampleAntiAliasingOptions = view.multiSampleAntiAliasingOptions.apply {
                this.enabled = enabled
                this.sampleCount = samples
            }
        } catch (_: Throwable) {
            view.multiSampleAntiAliasingOptions = view.multiSampleAntiAliasingOptions.apply {
                this.enabled = false
                this.sampleCount = 1
            }
        }
    }

    fun onResume() {
        if (!isDestroyed && !isFrameLoopRunning) {
            lastFrameNanos = 0L
            isFrameLoopRunning = true
            frameScheduler.post()
        }
    }

    fun onPause() {
        if (!isDestroyed && isFrameLoopRunning) {
            isFrameLoopRunning = false
            frameScheduler.remove()
        }
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        isFrameLoopRunning = false

        frameScheduler.remove()
        uiHelper.detach()

        worldCoordinator.destroy()

        swapChain?.let {
            engine.destroySwapChain(it)
            swapChain = null
        }
        engine.flushAndWait()

        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(camera.entity)
        EntityManager.get().destroy(cameraEntity)
        engine.destroy()
    }

    private fun createOpenGlEngineWithFallback(): Engine {
        return try {
            Engine.create(Engine.Backend.OPENGL)
        } catch (_: Throwable) {
            Engine.create()
        }
    }

    private inner class FrameCallback : ChoreographerHelper() {
        override fun onFrame(frameTimeNanos: Long) {
            if (isDestroyed || !uiHelper.isReadyToRender) return
            val activeSwapChain = swapChain ?: return

            if (startTimeNanos == 0L) {
                startTimeNanos = frameTimeNanos
            }
            val dtSeconds = if (lastFrameNanos == 0L) {
                1f / 60f
            } else {
                ((frameTimeNanos - lastFrameNanos) * 1e-9f).coerceIn(0.001f, 0.05f)
            }
            lastFrameNanos = frameTimeNanos

            val elapsedSeconds = ((frameTimeNanos - startTimeNanos) * 1e-9f)
            worldCoordinator.update(elapsedSeconds)
            cameraController.update(dtSeconds, camera)

            if (renderer.beginFrame(activeSwapChain, frameTimeNanos)) {
                renderer.render(view)
                renderer.endFrame()
            }
        }
    }

    private inner class SurfaceCallback : UiHelper.RendererCallback {
        override fun onNativeWindowChanged(surface: Surface) {
            swapChain?.let { engine.destroySwapChain(it) }
            swapChain = engine.createSwapChain(surface)
            val display = surfaceView.display
            if (display != null) {
                displayHelper.attach(renderer, display)
            }
        }

        override fun onDetachedFromSurface() {
            displayHelper.detach()
            swapChain?.let {
                engine.destroySwapChain(it)
                engine.flushAndWait()
                swapChain = null
            }
        }

        override fun onResized(width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            val aspect = width.toDouble() / height.toDouble()
            camera.setProjection(48.0, aspect, 0.35, 1800.0, Camera.Fov.VERTICAL)
            view.viewport = Viewport(0, 0, width, height)
            FilamentHelper.synchronizePendingFrames(engine)
        }
    }
}
