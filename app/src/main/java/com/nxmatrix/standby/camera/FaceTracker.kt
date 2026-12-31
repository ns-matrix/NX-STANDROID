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
    private val onPose: (Long, Int?, Float) -> Unit,
    private val onGaze: (Gaze?) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .enableTracking()
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build(),
    )
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var lastFrame = 0L
    private var target: Int? = null
    private var lastSeen = 0L
    @Volatile private var closed = false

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
                if (closed) return@addOnSuccessListener
                val face = faces.firstOrNull { target != null && it.trackingId == target }
                    ?: faces.maxByOrNull { it.boundingBox.width() }
                val single = faces.singleOrNull()?.takeIf { kotlin.math.abs(it.headEulerAngleY) < 26f }
                onPose(now, single?.trackingId, single?.headEulerAngleZ ?: 0f)
                if (face != null) {
                    target = face.trackingId
                    lastSeen = now
                    val box = face.boundingBox
                    val gaze = Helpers.gaze(box.exactCenterX(), box.exactCenterY(), width, height)
                    onGaze(gaze.copy(smile = face.smilingProbability ?: 0f))
                } else if (now - lastSeen > 450) {
                    target = null
                    onGaze(null)
                }
            }
            .addOnFailureListener { if (!closed) onGaze(null) }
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
