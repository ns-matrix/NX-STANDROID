package com.nxmatrix.standby.camera

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.nxmatrix.standby.logic.Gaze
import com.nxmatrix.standby.logic.Helpers
import java.util.concurrent.Executors

/**
 * Finds the nearest face with the front camera, on the device. No frame is stored or sent.
 * The caller must hold the CAMERA permission.
 */
class FaceTracker(
    private val activity: ComponentActivity,
    private val onGaze: (Gaze?) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .build(),
    )
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var lastFrame = 0L
    private var closed = false

    fun start() {
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            if (closed) return@addListener
            try {
                val cameras = future.get()
                val useCase = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                useCase.setAnalyzer(executor, ::analyze)
                cameras.bindToLifecycle(activity, CameraSelector.DEFAULT_FRONT_CAMERA, useCase)
                provider = cameras
                analysis = useCase
            } catch (e: Exception) {
                onGaze(null) // No front camera, or the camera is busy.
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    @OptIn(ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val image = proxy.image
        val now = SystemClock.elapsedRealtime()
        // About 8 frames a second is enough for eyes and saves battery.
        if (image == null || now - lastFrame < 120 || closed) {
            proxy.close()
            return
        }
        lastFrame = now
        @Suppress("DEPRECATION")
        val display = activity.windowManager.defaultDisplay.rotation
        analysis?.targetRotation = display
        val rotation = proxy.imageInfo.rotationDegrees
        val sideways = rotation == 90 || rotation == 270
        val width = if (sideways) proxy.height else proxy.width
        val height = if (sideways) proxy.width else proxy.height
        detector.process(InputImage.fromMediaImage(image, rotation))
            .addOnSuccessListener { faces ->
                val face = faces.maxByOrNull { it.boundingBox.width() }?.boundingBox
                if (!closed) {
                    onGaze(
                        face?.let { Helpers.gaze(it.exactCenterX(), it.exactCenterY(), width, height) },
                    )
                }
            }
            .addOnCompleteListener { proxy.close() }
    }

    fun stop() {
        closed = true
        analysis?.let {
            it.clearAnalyzer()
            provider?.unbind(it)
        }
        detector.close()
        executor.shutdown()
    }
}
