package com.shubham.speakingclock.security

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

/**
 * Single still photo from the front camera using the platform Camera2 API (no extra library).
 * The camera is opened only for the capture (about 1–2 s) and closed immediately. Android shows
 * its normal camera-in-use indicator, and refuses camera access to apps that are not in the
 * foreground; such refusals are reported, never worked around.
 */
object FrontCamera {
    sealed class Result {
        class Ok(val jpeg: ByteArray) : Result()
        class Failed(val reason: String) : Result()
    }

    fun hasPermission(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    const val FRONT = CameraCharacteristics.LENS_FACING_FRONT
    const val BACK = CameraCharacteristics.LENS_FACING_BACK

    fun cameraId(c: Context, facing: Int): String? = try {
        val cm = c.getSystemService(CameraManager::class.java)
        cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing }
    } catch (_: Exception) { null }

    fun frontCameraId(c: Context): String? = cameraId(c, FRONT)

    /** [displayRotation] is the activity's Surface.ROTATION_* value, used to store the photo upright. */
    @SuppressLint("MissingPermission")
    suspend fun capture(context: Context, displayRotation: Int, facing: Int = FRONT): Result = withContext(Dispatchers.Default) {
        if (!hasPermission(context)) return@withContext Result.Failed("camera permission not granted")
        val cm = context.getSystemService(CameraManager::class.java)
        val id = cameraId(context, facing) ?: return@withContext Result.Failed(
            if (facing == FRONT) "no front camera on this device" else "no back camera on this device")
        val ch = cm.getCameraCharacteristics(id)
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: return@withContext Result.Failed("front camera has no usable output")
        val jpegSize = closest(map.getOutputSizes(ImageFormat.JPEG), 640 * 480)
        val previewSize = closest(map.getOutputSizes(ImageFormat.YUV_420_888), 320 * 240)
        val sensor = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        val rotationDeg = when (displayRotation) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }

        val thread = HandlerThread("front-capture").apply { start() }
        val handler = Handler(thread.looper)
        val jpegReader = ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 1)
        // Preview frames only let auto-exposure adapt to the light; each frame is dropped at once.
        val previewReader = ImageReader.newInstance(previewSize.width, previewSize.height, ImageFormat.YUV_420_888, 2)
        previewReader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.close() }, handler)
        var device: CameraDevice? = null
        var session: CameraCaptureSession? = null
        try {
            withTimeout(8_000) {
                val dev = open(cm, id, handler).also { device = it }
                val ses = session(dev, listOf(previewReader.surface, jpegReader.surface), handler).also { session = it }
                val preview = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(previewReader.surface)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                }.build()
                ses.setRepeatingRequest(preview, null, handler)
                delay(1_200)
                val still = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(jpegReader.surface)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    // Front camera: sensor orientation plus display rotation gives an upright photo.
                    set(CaptureRequest.JPEG_ORIENTATION, (sensor + rotationDeg) % 360)
                    set(CaptureRequest.JPEG_QUALITY, 70.toByte())
                }.build()
                Result.Ok(still(ses, still, jpegReader, handler))
            }
        } catch (_: TimeoutCancellationException) {
            Result.Failed("camera did not respond in time")
        } catch (e: CancellationException) {
            throw e
        } catch (e: CameraAccessException) {
            Result.Failed(when (e.reason) {
                CameraAccessException.CAMERA_DISABLED -> "Android blocked the camera (app not in the foreground, screen locked, or camera disabled)"
                CameraAccessException.CAMERA_IN_USE, CameraAccessException.MAX_CAMERAS_IN_USE -> "camera is in use by another app"
                CameraAccessException.CAMERA_DISCONNECTED -> "camera became unavailable"
                else -> "camera error"
            })
        } catch (_: SecurityException) {
            Result.Failed("camera permission not granted")
        } catch (e: Exception) {
            Result.Failed("camera error: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            runCatching { session?.close() }
            runCatching { device?.close() }
            jpegReader.close(); previewReader.close()
            thread.quitSafely()
        }
    }

    private fun closest(sizes: Array<Size>?, targetArea: Int): Size =
        sizes.orEmpty().minByOrNull { abs(it.width * it.height - targetArea) } ?: Size(640, 480)

    @SuppressLint("MissingPermission")
    private suspend fun open(cm: CameraManager, id: String, handler: Handler): CameraDevice =
        suspendCancellableCoroutine { cont ->
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (cont.isActive) cont.resume(camera) else camera.close()
                }
                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cont.isActive) cont.resumeWithException(CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED))
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    val reason = when (error) {
                        ERROR_CAMERA_DISABLED -> CameraAccessException.CAMERA_DISABLED
                        ERROR_CAMERA_IN_USE, ERROR_MAX_CAMERAS_IN_USE -> CameraAccessException.CAMERA_IN_USE
                        else -> CameraAccessException.CAMERA_ERROR
                    }
                    if (cont.isActive) cont.resumeWithException(CameraAccessException(reason))
                }
            }, handler)
        }

    @Suppress("DEPRECATION") // SessionConfiguration needs API 28; this overload covers API 26+.
    private suspend fun session(dev: CameraDevice, surfaces: List<Surface>, handler: Handler): CameraCaptureSession =
        suspendCancellableCoroutine { cont ->
            dev.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) { if (cont.isActive) cont.resume(session) }
                override fun onConfigureFailed(session: CameraCaptureSession) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("capture session could not be configured"))
                }
            }, handler)
        }

    private suspend fun still(ses: CameraCaptureSession, req: CaptureRequest, reader: ImageReader, handler: Handler): ByteArray =
        suspendCancellableCoroutine { cont ->
            reader.setOnImageAvailableListener({ r ->
                r.acquireNextImage()?.use { img ->
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                    if (cont.isActive) cont.resume(bytes)
                }
            }, handler)
            ses.capture(req, null, handler)
        }
}
