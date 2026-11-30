package com.trainig.measure.ui.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.trainig.measure.vision.CameraIntrinsics
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BoundCamera(
    val camera: Camera,
    val capture: ImageCapture,
    val intrinsics: CameraIntrinsics?,
)

/** CameraX setup: 4:3 preview, full-resolution capture, ~640×480 analysis frames. */
@OptIn(ExperimentalCamera2Interop::class)
object CameraBinder {

    suspend fun provider(context: Context): ProcessCameraProvider = suspendCancellableCoroutine { cont ->
        val f = ProcessCameraProvider.getInstance(context)
        f.addListener({
            try {
                cont.resume(f.get())
            } catch (e: Exception) {
                cont.resumeWithException(e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun bind(
        provider: ProcessCameraProvider,
        owner: LifecycleOwner,
        previewView: PreviewView,
        analysisExecutor: Executor,
        analyzer: ImageAnalysis.Analyzer,
    ): BoundCamera {
        val selector = CameraSelector.DEFAULT_BACK_CAMERA
        val info = selector.filter(provider.availableCameraInfos).firstOrNull()
        val c2 = info?.let { Camera2CameraInfo.from(it) }
        val hwCorrection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            c2?.getCameraCharacteristic(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES)
                ?.contains(CameraMetadata.DISTORTION_CORRECTION_MODE_HIGH_QUALITY) == true
        } else false

        val ratio = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        val preview = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build())
            .build()
        val captureBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(ratio)
                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    .build()
            )
        if (hwCorrection && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Camera2Interop.Extender(captureBuilder).setCaptureRequestOption(
                CaptureRequest.DISTORTION_CORRECTION_MODE, CaptureRequest.DISTORTION_CORRECTION_MODE_HIGH_QUALITY,
            )
        }
        val capture = captureBuilder.build()
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(ratio)
                    .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        analysis.setAnalyzer(analysisExecutor, analyzer)

        provider.unbindAll()
        val camera = provider.bindToLifecycle(owner, selector, preview, capture, analysis)
        preview.surfaceProvider = previewView.surfaceProvider
        return BoundCamera(camera, capture, c2?.let { readIntrinsics(it, hwCorrection) })
    }

    /** Lens intrinsics and distortion from Camera2, or an estimate from focal length and sensor size. */
    private fun readIntrinsics(c2: Camera2CameraInfo, hwCorrection: Boolean): CameraIntrinsics? {
        val active = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val cal = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)
            if (cal != null && cal.size >= 4 && cal[0] > 0f && cal[1] > 0f) {
                // Calibration is relative to the pre-correction array; the active array sits inside it.
                val pre = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)
                val offX = if (pre != null) active.left - pre.left else 0
                val offY = if (pre != null) active.top - pre.top else 0
                val d = c2.getCameraCharacteristic(CameraCharacteristics.LENS_DISTORTION)
                // Camera2 order: k1, k2, k3, p1, p2 → OpenCV order: k1, k2, p1, p2, k3.
                val dist = d?.takeIf { it.size >= 5 }?.let { doubleArrayOf(it[0].toDouble(), it[1].toDouble(), it[3].toDouble(), it[4].toDouble(), it[2].toDouble()) }
                return CameraIntrinsics(
                    fx = cal[0].toDouble(), fy = cal[1].toDouble(),
                    cx = (cal[2] - offX).toDouble(), cy = (cal[3] - offY).toDouble(),
                    arrayWidth = active.width(), arrayHeight = active.height(),
                    distortion = dist, hardwareCorrected = hwCorrection, calibrated = true,
                )
            }
        }
        val focal = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val phys = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (focal != null && phys != null && phys.width > 0) {
            val fx = focal / phys.width * active.width()
            val fy = focal / phys.height * active.height()
            return CameraIntrinsics(fx.toDouble(), fy.toDouble(), active.width() / 2.0, active.height() / 2.0, active.width(), active.height(), hardwareCorrected = hwCorrection)
        }
        return CameraIntrinsics.estimated(active.width(), active.height()).copy(hardwareCorrected = hwCorrection)
    }

    /** Captures a full-resolution JPEG; returns bytes and the rotation needed to make it upright. */
    suspend fun takePicture(capture: ImageCapture, executor: Executor): Pair<ByteArray, Int> =
        suspendCancellableCoroutine { cont ->
            capture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val buf = image.planes[0].buffer
                        buf.rewind()
                        val bytes = ByteArray(buf.remaining())
                        buf.get(bytes)
                        cont.resume(bytes to image.imageInfo.rotationDegrees)
                    } catch (e: Exception) {
                        cont.resumeWithException(e)
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    cont.resumeWithException(exception)
                }
            })
        }

    /** Focus and meter on the tapped point, and keep that focus (no auto-cancel). */
    fun focusAt(bound: BoundCamera, previewView: PreviewView, x: Float, y: Float) {
        val point = previewView.meteringPointFactory.createPoint(x, y)
        bound.camera.cameraControl.startFocusAndMetering(
            FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                .disableAutoCancel()
                .build()
        )
    }
}
