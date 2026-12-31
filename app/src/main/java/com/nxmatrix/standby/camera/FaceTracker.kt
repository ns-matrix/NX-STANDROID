package com.nxmatrix.standby.camera

import android.os.SystemClock
import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import com.nxmatrix.standby.logic.Movement
import com.google.mlkit.vision.pose.*
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.nxmatrix.standby.logic.Wave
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
    private val onCaption: (String) -> Unit,
    private val onWave: (() -> Unit)?,
    private val onPose: (Long, Int?, Float) -> Unit,
    private val onGaze: (Gaze?) -> Unit,
) {
    private val movement = Movement()
    private val preview = Preview.Builder().build()
    private var previewRequested = false
    fun attach(view: PreviewView?) {
        if (closed) return
        previewRequested = view != null
        preview.setSurfaceProvider(view?.surfaceProvider)
        val cameras = provider ?: return
        if (view == null) cameras.unbind(preview)
        else if (!cameras.isBound(preview)) runCatching {
            cameras.bindToLifecycle(activity, CameraSelector.DEFAULT_FRONT_CAMERA, preview)
        }.onFailure { onCaption("Preview unavailable") }
    }
    private val wave = Wave()
    private val wrists = PoseDetection.getClient(
        PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build())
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
                if (previewRequested) runCatching {
                    cameras.bindToLifecycle(activity, CameraSelector.DEFAULT_FRONT_CAMERA, preview)
                }.onFailure { onCaption("Preview unavailable") }
                provider = cameras
                analysis = useCase
            } catch (e: Exception) {
                onCaption("Front camera unavailable")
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
        val frame = InputImage.fromMediaImage(image, rotation)
        detector.process(frame)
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
            .addOnCompleteListener { task ->
                val box = if (task.isSuccessful) task.result.singleOrNull()?.boundingBox else null
                val client = wrists
                if (closed || box == null || box.width() == 0) {
                    if (!closed) onCaption(if (task.isSuccessful && task.result.size > 1)
                        "One person at a time" else "Move into view")
                    movement.walking(now, null)
                    wave.sample(now, -1, 0f)
                    proxy.close()
                } else {
                    client.process(frame).addOnSuccessListener { pose ->
                        if (!closed) {
                            fun ankle(type: Int) = pose.getPoseLandmark(type)
                                ?.takeIf { it.inFrameLikelihood > 0.78f }?.position?.y
                            val left = ankle(PoseLandmark.LEFT_ANKLE)
                            val right = ankle(PoseLandmark.RIGHT_ANKLE)
                            val walking = movement.walking(now, if (left != null && right != null)
                                (left - right) / box.height().coerceAtLeast(1) else null)
                            val wrist = listOf(PoseLandmark.LEFT_WRIST, PoseLandmark.RIGHT_WRIST)
                                .mapNotNull { pose.getPoseLandmark(it) }
                                .filter { it.inFrameLikelihood >= 0.60f &&
                                    it.position.y < box.bottom + box.height() * 0.50f }
                                .minByOrNull { it.position.y }
                            val waved = wave.sample(now, wrist?.landmarkType ?: -1,
                                ((wrist?.position?.x ?: 0f) - box.exactCenterX()) / box.width())
                            onCaption(when {
                                waved -> "Waving"
                                wrist != null -> "Hand raised"
                                walking -> "Possible walking"
                                else -> "In view"
                            })
                            if (waved) onWave?.invoke()
                        }
                    }.addOnCompleteListener { proxy.close() }
                }
            }
    }

    fun stop() {
        closed = true
        analysis?.let {
            it.clearAnalyzer()
            provider?.unbind(it, preview)
        }
        preview.setSurfaceProvider(null)
        wrists.close()
        detector.close()
        executor.shutdown()
    }
}
