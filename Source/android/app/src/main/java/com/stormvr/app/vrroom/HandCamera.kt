package com.stormvr.app.vrroom

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.util.Log
import android.view.Surface
import kotlin.math.abs
import kotlin.math.min

/** Uma sessão de câmera traseira. O controle roda na main thread e os frames em uma thread própria. */
internal class HandCamera(
    context: Context,
    private val rotation: Int,
    private val preview: SurfaceTexture?,
    private val wantsHands: Boolean,
    private val onFrame: (Image, CameraImageGeometry) -> Unit,
    private val onStarted: () -> Unit,
    private val onError: (String) -> Unit,
    private val onClosed: () -> Unit
) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    private var images: Handler? = null
    private var reader: ImageReader? = null
    private var surface: Surface? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var opening = false
    @Volatile var closing = false
        private set
    @Volatile var geometry: CameraImageGeometry? = null
        private set

    @SuppressLint("MissingPermission") // A Activity verifica CAMERA antes de chamar start.
    fun start() {
        try {
            val id = manager.cameraIdList.firstOrNull {
                val c = manager.getCameraCharacteristics(it)
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
                    c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                        ?.getOutputSizes(ImageFormat.YUV_420_888)?.isNotEmpty() == true
            } ?: error("Nenhuma câmera traseira disponível")
            val c = manager.getCameraCharacteristics(id)
            val streams = checkNotNull(c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
            val yuvSizes = streams.getOutputSizes(ImageFormat.YUV_420_888)
            val previewSizes = streams.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            val size = yuvSizes.minBy { abs(it.width.toLong() * it.height - 640L * 480L) }
            val previewSize = if (size in previewSizes) size else previewSizes.minByOrNull {
                // Primeiro mantém a proporção em comum com o YUV, depois aproxima a resolução.
                abs(it.width.toDouble() / it.height - size.width.toDouble() / size.height) * 1e7 +
                    abs(it.width.toLong() * it.height - size.width.toLong() * size.height)
            }
            val degrees = CameraImageGeometry.rotationForDisplay(
                c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90, rotation
            )
            val frameGeometry = geometry(c, size, degrees)
            if (wantsHands) {
                val thread = HandlerThread("vr-camera-frames").also { it.start() }
                worker = thread
                val handler = Handler(thread.looper)
                images = handler
                reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3).also {
                    it.setOnImageAvailableListener({ source ->
                        try {
                            source.acquireLatestImage()?.use { image ->
                                if (!closing) onFrame(image, frameGeometry)
                            }
                        } catch (e: Exception) {
                            main.post { fail("Leitura: ${e.javaClass.simpleName}") }
                        }
                    }, handler)
                }
            }
            if (preview != null) {
                val outputSize = checkNotNull(previewSize)
                preview.setDefaultBufferSize(outputSize.width, outputSize.height)
                surface = Surface(preview)
                geometry = geometry(c, outputSize, degrees)
            }
            val focus = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                ?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) == true
            opening = true
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    opening = false
                    device = camera
                    if (closing) camera.close() else configure(camera, focus)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    opening = false
                    device = camera
                    if (closing) camera.close() else fail("Câmera desconectada")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    opening = false
                    device = camera
                    if (closing) camera.close() else fail("Camera2 (código $error)")
                }

                override fun onClosed(camera: CameraDevice) {
                    device = null
                    finishClose()
                }
            }, main)
        } catch (e: Exception) {
            opening = false
            fail("Abertura: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
        }
    }

    @Suppress("DEPRECATION") // Compatível com o minSdk 26.
    private fun configure(camera: CameraDevice, focus: Boolean) {
        val outputs = listOfNotNull(reader?.surface, surface)
        try {
            camera.createCaptureSession(outputs, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(configured: CameraCaptureSession) {
                    if (closing) {
                        configured.close()
                        return
                    }
                    session = configured
                    try {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                        outputs.forEach { request.addTarget(it) }
                        if (focus) request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        configured.setRepeatingRequest(request.build(), null, main)
                        Log.i("VRRoom", "Camera2 capturando")
                        onStarted()
                    } catch (e: Exception) {
                        fail("Captura: ${e.javaClass.simpleName}")
                    }
                }

                override fun onConfigureFailed(configured: CameraCaptureSession) {
                    configured.close()
                    fail("Não foi possível configurar a captura Camera2")
                }
            }, main)
        } catch (e: Exception) {
            fail("Configuração: ${e.javaClass.simpleName}")
        }
    }

    private fun fail(message: String) {
        if (closing) return
        onError(message)
        stop()
    }

    fun stop() {
        if (closing) return
        closing = true
        geometry = null
        session?.close()
        session = null
        val camera = device
        if (camera != null) camera.close()
        else if (!opening) finishClose()
    }

    private fun finishClose() {
        Log.i("VRRoom", "Camera2 fechada")
        surface?.release()
        surface = null
        val source = reader
        reader = null
        val handler = images
        val thread = worker
        if (handler == null) {
            main.post { onClosed() }
        } else {
            // Fecha na mesma fila das imagens, após o último callback que pode estar lendo um plane.
            handler.post {
                source?.close()
                thread?.quitSafely()
                main.post { onClosed() }
            }
        }
    }

    private fun geometry(c: CameraCharacteristics, size: Size, degrees: Int): CameraImageGeometry {
        val calibrated = c.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)
        val active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val preCorrection = c.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)
        val sensor = active ?: Rect(0, 0, size.width, size.height)
        val physical = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val pixels = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val fx = if (physical != null && pixels != null && focal != null) focal * pixels.width / physical.width else sensor.width() * 0.8f
        val fy = if (physical != null && pixels != null && focal != null) focal * pixels.height / physical.height else fx
        val hasCalibration = calibrated != null && calibrated[0] > 0f && calibrated[1] > 0f
        val scale = min(sensor.width().toFloat() / size.width, sensor.height().toFloat() / size.height)
        val left = sensor.exactCenterX() - size.width * scale / 2f
        val top = sensor.exactCenterY() - size.height * scale / 2f
        return CameraImageGeometry(
            size.width, size.height, degrees,
            (if (hasCalibration) calibrated!![0] else fx) / scale,
            (if (hasCalibration) calibrated!![1] else fy) / scale,
            ((if (hasCalibration) calibrated!![2] + (preCorrection?.left ?: 0) else sensor.exactCenterX()) - left) / scale,
            ((if (hasCalibration) calibrated!![3] + (preCorrection?.top ?: 0) else sensor.exactCenterY()) - top) / scale
        )
    }
}
