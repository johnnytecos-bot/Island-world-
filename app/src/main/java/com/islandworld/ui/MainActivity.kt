package com.islandworld.ui

import android.app.Activity
import android.os.Bundle
import android.view.SurfaceView
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.islandworld.R
import com.islandworld.engine.FilamentEngineController

/**
 * Full-screen Stage 1 native Android activity hosting the Filament 3D island view
 * with minimal unobtrusive camera reset and graphics quality controls.
 */
class MainActivity : Activity() {

    private lateinit var surfaceView: SurfaceView
    private var engineController: FilamentEngineController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureImmersiveWindow()
        setContentView(R.layout.activity_main)

        surfaceView = findViewById(R.id.islandSurfaceView)
        val resetButton = findViewById<ImageButton>(R.id.btnResetCamera)
        val qualityButton = findViewById<TextView>(R.id.btnQualityPreset)
        val hudContainer = findViewById<android.view.View>(R.id.hudOverlay)

        // Respect display cutouts & system bars cleanly while keeping 3D canvas full-screen
        ViewCompat.setOnApplyWindowInsetsListener(hudContainer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val pad = resources.getDimensionPixelSize(R.dimen.hud_margin)
            v.setPadding(bars.left + pad, bars.top + pad, bars.right + pad, bars.bottom + pad)
            insets
        }

        val controller = FilamentEngineController(this, surfaceView)
        engineController = controller

        surfaceView.setOnTouchListener(controller.cameraController)

        resetButton.setOnClickListener {
            controller.cameraController.resetToDefault()
        }

        qualityButton.text = controller.getQuality().displayLabel
        qualityButton.setOnClickListener {
            val next = controller.getQuality().next()
            controller.setQuality(next)
            qualityButton.text = next.displayLabel
        }
    }

    private fun configureImmersiveWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            configureImmersiveWindow()
        }
    }

    override fun onResume() {
        super.onResume()
        engineController?.onResume()
    }

    override fun onPause() {
        engineController?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        surfaceView.setOnTouchListener(null)
        engineController?.destroy()
        engineController = null
        super.onDestroy()
    }
}
