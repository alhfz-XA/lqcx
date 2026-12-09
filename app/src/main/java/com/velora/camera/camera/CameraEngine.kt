package com.velora.camera.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.velora.camera.storage.MediaStoreSaver
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class CameraEngine(
    private val context: Context,
    private val textureView: TextureView,
    private val listener: Listener
) {
    interface Listener {
        fun onCameraReady(maxZoom: Float, minExposure: Int, maxExposure: Int)
        fun onPhotoSaved(uri: String?)
        fun onCameraError(message: String)
        fun onFocusChanged(x: Float, y: Float, success: Boolean)
        fun onVideoSaved(uri: String?)
        fun onVideoRecordingChanged(recording: Boolean)
    }

    companion object {
        const val FLASH_OFF = 0
        const val FLASH_AUTO = 1
        const val FLASH_ON = 2
        const val FLASH_TORCH = 3
    }

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val saver = MediaStoreSaver(context)
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var storageWorker: HandlerThread? = null
    private var storageHandler: Handler? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewBuilder: CaptureRequest.Builder? = null
    private var cameraId: String? = null
    private var characteristics: CameraCharacteristics? = null
    private var previewSize: Size? = null
    private var previewSurface: Surface? = null
    private var frontCamera = false
    private var flashMode = FLASH_OFF
    private var zoomRatio = 1f
    private var exposure = 0
    private var closing = false
    private var mediaRecorder: MediaRecorder? = null
    private var videoFile: File? = null
    private var recording = false
    private var cameraGeneration = 0
    private var opening = false
    @Volatile private var active = false
    @Volatile private var capturePending = false

    fun start(front: Boolean) {
        active = true
        frontCamera = front
        startWorker()
        if (!textureView.isAvailable) {
            textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    openCamera()
                }
                override fun onSurfaceTextureSizeChanged(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    configureTransform()
                }
                override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture): Boolean = true
                override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) {}
            }
        } else {
            openCamera()
        }
    }

    private fun startWorker() {
        if (worker != null) return
        worker = HandlerThread("VeloraCameraWorker").also { it.start() }
        handler = Handler(worker!!.looper)
        storageWorker = HandlerThread("VeloraStorageWorker").also { it.start() }
        storageHandler = Handler(storageWorker!!.looper)
    }

    private fun openCamera() {
        if (!active || camera != null || opening || closing) return
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            listener.onCameraError("Izin kamera belum diberikan")
            return
        }
        try {
            val selected = manager.cameraIdList.firstOrNull { id ->
                val facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
                if (frontCamera) facing == CameraCharacteristics.LENS_FACING_FRONT
                else facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.firstOrNull()
            if (selected == null) {
                listener.onCameraError("Tidak ada kamera yang dapat digunakan")
                return
            }
            cameraId = selected
            characteristics = manager.getCameraCharacteristics(selected)
            configureOutputSizes()
            val requestGeneration = cameraGeneration
            opening = true
            manager.openCamera(selected, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    opening = false
                    if (requestGeneration != cameraGeneration || closing) {
                        device.close()
                        return
                    }
                    camera = device
                    createPreviewSession()
                }
                override fun onDisconnected(device: CameraDevice) {
                    opening = false
                    device.close()
                    if (camera === device) camera = null
                    listener.onCameraError("Kamera terputus")
                }
                override fun onError(device: CameraDevice, error: Int) {
                    opening = false
                    device.close()
                    if (camera === device) camera = null
                    listener.onCameraError("Camera2 error: $error")
                }
            }, handler)
        } catch (error: Exception) {
            opening = false
            listener.onCameraError("Kamera tidak dapat dibuka: ${error.message ?: "unknown error"}")
        }
    }

    private fun configureOutputSizes() {
        val chars = characteristics ?: return
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
        val available = map.getOutputSizes(android.graphics.SurfaceTexture::class.java)
            ?: arrayOf(Size(1280, 720))
        val viewRatio = if (textureView.height > 0) textureView.width.toFloat() / textureView.height else 9f / 16f
        previewSize = available
            .filter { it.width <= 1920 && it.height <= 1920 }
            .minByOrNull { size ->
                val ratio = min(size.width, size.height).toFloat() / max(size.width, size.height).toFloat()
                val longSide = max(size.width, size.height)
                abs(ratio - viewRatio) * 100000f + abs(1280 - longSide).toFloat()
            } ?: available.minByOrNullCompat { it.width.toFloat() * it.height.toFloat() }

        val jpegSizes = map.getOutputSizes(ImageFormat.JPEG)
        val largest = jpegSizes.maxByOrNullCompat { it.width.toLong() * it.height.toLong() }
            ?: Size(1920, 1080)
        reader?.close()
        reader = ImageReader.newInstance(largest.width, largest.height, ImageFormat.JPEG, 2)
        reader?.setOnImageAvailableListener({ imageReader ->
            var image: android.media.Image? = null
            try {
                image = imageReader.acquireNextImage()
                if (image != null) {
                    val plane = image.planes[0]
                    val buffer: ByteBuffer = plane.buffer
                    val data = ByteArray(buffer.remaining())
                    buffer.get(data)
                    image.close()
                    image = null
                    capturePending = false
                    val saveHandler = storageHandler
                    if (saveHandler != null) {
                        saveHandler.post {
                            try {
                                listener.onPhotoSaved(saver.saveJpeg(data))
                            } catch (error: Exception) {
                                listener.onCameraError("Gagal menyimpan foto: ${error.message ?: "storage error"}")
                            }
                        }
                    } else {
                        listener.onCameraError("Penyimpanan kamera sedang ditutup")
                    }
                } else {
                    capturePending = false
                }
            } catch (error: Exception) {
                capturePending = false
                listener.onCameraError("Gagal menyimpan foto: ${error.message ?: "storage error"}")
            } finally {
                image?.close()
            }
        }, handler)
    }

    private fun createPreviewSession() {
        val device = camera ?: return
        val texture = textureView.surfaceTexture ?: return
        val size = previewSize ?: Size(1280, 720)
        try {
            texture.setDefaultBufferSize(size.width, size.height)
            previewSurface?.release()
            previewSurface = Surface(texture)
            val preview = previewSurface ?: return
            val jpegSurface = reader?.surface ?: return
            previewBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(preview)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }
            val sessionGeneration = cameraGeneration
            device.createCaptureSession(listOf(preview, jpegSurface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(configured: CameraCaptureSession) {
                    if (camera == null || sessionGeneration != cameraGeneration) {
                        configured.close()
                        return
                    }
                    session?.close()
                    session = configured
                    applyRequest()
                    val chars = characteristics
                    val maxZoom = chars?.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
                    val range = chars?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                    listener.onCameraReady(maxZoom, range?.lower ?: 0, range?.upper ?: 0)
                    configureTransform()
                }
                override fun onConfigureFailed(configured: CameraCaptureSession) {
                    listener.onCameraError("Gagal menyiapkan preview kamera")
                }
            }, handler)
        } catch (error: Exception) {
            listener.onCameraError("Preview gagal: ${error.message ?: "camera session error"}")
        }
    }

    private fun applyRequest() {
        try {
            val builder = previewBuilder ?: return
            val currentSession = session ?: return
            applyZoom(builder)
            applyFlash(builder, false)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposure)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
            currentSession.setRepeatingRequest(builder.build(), null, handler)
        } catch (error: Exception) {
            listener.onCameraError("Preview request gagal: ${error.message ?: "request error"}")
        }
    }

    private fun applyFlash(builder: CaptureRequest.Builder, still: Boolean) {
        val hasFlash = characteristics?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true && !frontCamera
        if (!hasFlash) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            return
        }
        when (flashMode) {
            FLASH_TORCH -> {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
            }
            FLASH_AUTO -> {
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                builder.set(CaptureRequest.CONTROL_AE_MODE, if (still) CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH else CaptureRequest.CONTROL_AE_MODE_ON)
            }
            FLASH_ON -> {
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                builder.set(CaptureRequest.CONTROL_AE_MODE, if (still) CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH else CaptureRequest.CONTROL_AE_MODE_ON)
            }
            else -> {
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }
        }
    }

    private fun currentCropRegion(): Rect? {
        val active = characteristics?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return null
        val maxZoom = characteristics?.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        val value = zoomRatio.coerceIn(1f, max(1f, maxZoom))
        val cropWidth = (active.width() / value).toInt().coerceAtLeast(1)
        val cropHeight = (active.height() / value).toInt().coerceAtLeast(1)
        val left = active.centerX() - cropWidth / 2
        val top = active.centerY() - cropHeight / 2
        return Rect(left, top, left + cropWidth, top + cropHeight)
    }

    private fun applyZoom(builder: CaptureRequest.Builder) {
        val crop = currentCropRegion() ?: return
        builder.set(CaptureRequest.SCALER_CROP_REGION, crop)
    }

    fun setZoom(value: Float) {
        val maxZoom = characteristics?.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        zoomRatio = value.coerceIn(1f, max(1f, maxZoom))
        applyRequest()
    }

    fun getZoom(): Float = zoomRatio

    fun setFlash(value: Int) {
        flashMode = value.coerceIn(FLASH_OFF, FLASH_TORCH)
        applyRequest()
    }

    fun getFlash(): Int = flashMode

    fun setExposureCompensation(value: Int) {
        val range = characteristics?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        exposure = if (range != null) value.coerceIn(range.lower, range.upper) else 0
        applyRequest()
    }

    fun focusAt(viewX: Float, viewY: Float, viewWidth: Int, viewHeight: Int) {
        val active = characteristics?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val currentSession = session
        val builder = previewBuilder
        if (active == null || currentSession == null || builder == null || viewWidth <= 0 || viewHeight <= 0) return
        val maxAf = characteristics?.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        val maxAe = characteristics?.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
        val afModes = characteristics?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
        val supportsAutoFocus = afModes.contains(CaptureRequest.CONTROL_AF_MODE_AUTO)
        if (maxAf <= 0 && maxAe <= 0) {
            listener.onFocusChanged(viewX, viewY, false)
            return
        }
        val normalizedX = (viewX / viewWidth).coerceIn(0f, 1f)
        val normalizedY = (viewY / viewHeight).coerceIn(0f, 1f)
        val sensorOrientation = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val rotation = (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val displayDegrees = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val rotationDegrees = if (frontCamera) (sensorOrientation + displayDegrees) % 360
            else (sensorOrientation - displayDegrees + 360) % 360
        val sensorPoint = when (rotationDegrees) {
            90 -> Pair(normalizedY, 1f - normalizedX)
            180 -> Pair(1f - normalizedX, 1f - normalizedY)
            270 -> Pair(1f - normalizedY, normalizedX)
            else -> Pair(normalizedX, normalizedY)
        }
        val crop = currentCropRegion() ?: active
        val sensorX = crop.left + (sensorPoint.first * crop.width()).toInt()
        val sensorY = crop.top + (sensorPoint.second * crop.height()).toInt()
        val half = min(crop.width(), crop.height()) / 12
        val box = Rect(
            (sensorX - half).coerceIn(crop.left, crop.right - 1),
            (sensorY - half).coerceIn(crop.top, crop.bottom - 1),
            (sensorX + half).coerceIn(crop.left + 1, crop.right),
            (sensorY + half).coerceIn(crop.top + 1, crop.bottom)
        )
        val region = MeteringRectangle(box, MeteringRectangle.METERING_WEIGHT_MAX)
        try {
            if (maxAf > 0 && supportsAutoFocus) {
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            }
            if (maxAe > 0) builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
            currentSession.capture(builder.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    listener.onFocusChanged(viewX, viewY, true)
                    try {
                        if (maxAf > 0 && supportsAutoFocus) {
                            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
                            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }
                        currentSession.setRepeatingRequest(builder.build(), null, handler)
                    } catch (_: Exception) {}
                }
            }, handler)
        } catch (error: Exception) {
            listener.onFocusChanged(viewX, viewY, false)
        }
    }

    fun takePhoto() {
        val device = camera
        val currentSession = session
        val output = reader?.surface
        if (device == null || currentSession == null || output == null) {
            listener.onCameraError("Kamera belum siap")
            return
        }
        if (capturePending) return
        capturePending = true
        try {
            val capture = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(output)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                applyZoom(this)
                applyFlash(this, true)
                val range = characteristics?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                if (range != null) set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposure.coerceIn(range.lower, range.upper))
                set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation())
            }
            currentSession.capture(capture.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    applyRequest()
                }
                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: android.hardware.camera2.CaptureFailure) {
                    capturePending = false
                    listener.onCameraError("Pengambilan foto gagal di sensor kamera")
                }
            }, handler)
        } catch (error: Exception) {
            capturePending = false
            listener.onCameraError("Gagal mengambil foto: ${error.message ?: "capture error"}")
        }
    }

    private fun jpegOrientation(): Int {
        val sensor = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val rotation = (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val deviceDegrees = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val result = if (frontCamera) sensor - deviceDegrees else sensor + deviceDegrees
        return (result + 360) % 360
    }

    fun switchCamera(front: Boolean) {
        if (recording) stopVideoRecording()
        frontCamera = front
        closeCameraOnly()
        start(front)
    }

    fun isRecordingVideo(): Boolean = recording

    fun startVideoRecording() {
        val activeHandler = handler ?: return
        activeHandler.post {
            if (recording) return@post
            val device = camera
            val preview = previewSurface
            val chars = characteristics
            if (device == null || preview == null || chars == null) {
                listener.onCameraError("Kamera belum siap untuk video")
                return@post
            }
            try {
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val supported = map?.getOutputSizes(MediaRecorder::class.java)
                val videoSize = supported?.filter { it.width <= 1920 && it.height <= 1080 }
                    ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                    ?: Size(1280, 720)
                val moviesDirectory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
                if (!moviesDirectory.exists()) moviesDirectory.mkdirs()
                val file = File(moviesDirectory, "VELORA_VIDEO_${System.currentTimeMillis()}.mp4")
                videoFile = file
                val recorder = MediaRecorder()
                recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                recorder.setVideoSize(videoSize.width, videoSize.height)
                recorder.setVideoFrameRate(30)
                recorder.setVideoEncodingBitRate(8_000_000)
                recorder.setOutputFile(file.absolutePath)
                recorder.setOrientationHint(jpegOrientation())
                recorder.prepare()
                mediaRecorder = recorder
                val recordSurface = recorder.surface
                val recordGeneration = cameraGeneration
                session?.close()
                device.createCaptureSession(listOf(preview, recordSurface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(configured: CameraCaptureSession) {
                        if (recordGeneration != cameraGeneration || camera !== device) {
                            configured.close()
                            try { recorder.reset(); recorder.release() } catch (_: Exception) {}
                            return
                        }
                        try {
                            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                                addTarget(preview)
                                addTarget(recordSurface)
                                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                                applyFlash(this, false)
                                applyZoom(this)
                            }
                            session = configured
                            configured.setRepeatingRequest(request.build(), null, handler)
                            recorder.start()
                            recording = true
                            listener.onVideoRecordingChanged(true)
                        } catch (error: Exception) {
                            try { recorder.reset(); recorder.release() } catch (_: Exception) {}
                            mediaRecorder = null
                            try { file.delete() } catch (_: Exception) {}
                            videoFile = null
                            listener.onCameraError("Perekaman tidak dapat dimulai: ${error.message ?: "recorder error"}")
                            createPreviewSession()
                        }
                    }
                    override fun onConfigureFailed(configured: CameraCaptureSession) {
                        try { configured.close() } catch (_: Exception) {}
                        try { recorder.reset(); recorder.release() } catch (_: Exception) {}
                        mediaRecorder = null
                        try { file.delete() } catch (_: Exception) {}
                        videoFile = null
                        listener.onCameraError("Konfigurasi video tidak didukung")
                        createPreviewSession()
                    }
                }, handler)
            } catch (error: Exception) {
                try { mediaRecorder?.reset(); mediaRecorder?.release() } catch (_: Exception) {}
                mediaRecorder = null
                try { videoFile?.delete() } catch (_: Exception) {}
                videoFile = null
                listener.onCameraError("Video gagal disiapkan: ${error.message ?: "recorder error"}")
            }
        }
    }

    fun stopVideoRecording() {
        val activeHandler = handler
        if (activeHandler == null) return
        activeHandler.post {
            if (!recording) return@post
            try { session?.stopRepeating() } catch (_: Exception) {}
            try { session?.abortCaptures() } catch (_: Exception) {}
            try { mediaRecorder?.stop() } catch (error: Exception) {
                listener.onCameraError("Rekaman terlalu singkat atau gagal dihentikan")
            }
            try { mediaRecorder?.reset(); mediaRecorder?.release() } catch (_: Exception) {}
            mediaRecorder = null
            recording = false
            listener.onVideoRecordingChanged(false)
            val completedFile = videoFile
            videoFile = null
            if (completedFile != null && completedFile.exists() && completedFile.length() > 1024L) {
                storageHandler?.post {
                    try {
                        val uri = saver.saveVideo(completedFile)
                        listener.onVideoSaved(uri)
                    } catch (error: Exception) {
                        listener.onCameraError("Video gagal disimpan ke galeri: ${error.message ?: "storage error"}")
                    } finally {
                        try { completedFile.delete() } catch (_: Exception) {}
                    }
                }
            }
            try { session?.close() } catch (_: Exception) {}
            session = null
            createPreviewSession()
        }
    }

    private fun closeCameraOnly() {
        cameraGeneration += 1
        opening = false
        capturePending = false
        if (!recording && mediaRecorder != null) {
            try { mediaRecorder?.reset(); mediaRecorder?.release() } catch (_: Exception) {}
            mediaRecorder = null
            try { videoFile?.delete() } catch (_: Exception) {}
            videoFile = null
        }
        try { session?.close() } catch (_: Exception) {}
        session = null
        try { camera?.close() } catch (_: Exception) {}
        camera = null
        try { reader?.close() } catch (_: Exception) {}
        reader = null
        try { previewSurface?.release() } catch (_: Exception) {}
        previewSurface = null
    }

    private fun configureTransform() {
        val size = previewSize ?: return
        val viewWidth = textureView.width
        val viewHeight = textureView.height
        if (viewWidth <= 0 || viewHeight <= 0) return
        val sensorOrientation = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val rotation = (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val displayDegrees = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val rotationDegrees = if (frontCamera) {
            (sensorOrientation + displayDegrees) % 360
        } else {
            (sensorOrientation - displayDegrees + 360) % 360
        }
        val centerX = viewWidth / 2f
        val centerY = viewHeight / 2f
        val matrix = Matrix()
        matrix.setRotate(rotationDegrees.toFloat(), centerX, centerY)
        val mapped = RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
        matrix.mapRect(mapped)
        val scale = max(viewWidth / mapped.width(), viewHeight / mapped.height())
        matrix.postScale(scale, scale, centerX, centerY)
        textureView.setTransform(matrix)
    }

    fun close() {
        active = false
        closing = true
        if (recording) {
            try { session?.stopRepeating() } catch (_: Exception) {}
            try { session?.abortCaptures() } catch (_: Exception) {}
            try { mediaRecorder?.stop() } catch (_: Exception) {}
            try { mediaRecorder?.reset(); mediaRecorder?.release() } catch (_: Exception) {}
            mediaRecorder = null
            recording = false
            listener.onVideoRecordingChanged(false)
            val completedFile = videoFile
            videoFile = null
            if (completedFile != null && completedFile.exists() && completedFile.length() > 1024L) {
                storageHandler?.post {
                    try { listener.onVideoSaved(saver.saveVideo(completedFile)) }
                    catch (error: Exception) { listener.onCameraError("Video gagal disimpan: ${error.message ?: "storage error"}") }
                    finally { try { completedFile.delete() } catch (_: Exception) {} }
                }
            }
        }
        closeCameraOnly()
        worker?.quitSafely()
        storageWorker?.quitSafely()
        worker = null
        handler = null
        storageWorker = null
        storageHandler = null
        closing = false
    }

    private fun <T> Array<T>.maxByOrNullCompat(selector: (T) -> Long): T? {
        if (isEmpty()) return null
        var best = this[0]
        var bestValue = selector(best)
        for (index in 1 until size) {
            val value = selector(this[index])
            if (value > bestValue) {
                best = this[index]
                bestValue = value
            }
        }
        return best
    }

    private fun <T> Array<T>.minByOrNullCompat(selector: (T) -> Float): T? {
        if (isEmpty()) return null
        var best = this[0]
        var bestValue = selector(best)
        for (index in 1 until size) {
            val value = selector(this[index])
            if (value < bestValue) {
                best = this[index]
                bestValue = value
            }
        }
        return best
    }
}
