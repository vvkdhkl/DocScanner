package com.docscanner

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.docscanner.data.DocumentRepository
import com.docscanner.databinding.ActivityCameraBinding
import com.docscanner.processor.DocumentDetector
import com.docscanner.processor.ImageProcessor
import com.docscanner.utils.BitmapUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class CameraActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCameraBinding
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var repository: DocumentRepository

    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var imageAnalyzer: ImageAnalysis? = null
    private var isFlashOn = false
    private var isCapturing = false
    private var autoCapturePending = false

    // Detection state
    private var detectionStableCount = 0
    private val STABILITY_THRESHOLD = 12  // ~0.4s at 30fps

    companion object {
        private const val TAG = "CameraActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCameraBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = DocumentRepository(this)
        cameraExecutor = Executors.newSingleThreadExecutor()

        setupUI()
        startCamera()
    }

    private fun setupUI() {
        binding.btnBack.setOnClickListener { finish() }

        binding.btnFlash.setOnClickListener {
            isFlashOn = !isFlashOn
            camera?.cameraControl?.enableTorch(isFlashOn)
            binding.btnFlash.setImageResource(
                if (isFlashOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off
            )
        }

        binding.btnCapture.setOnClickListener {
            if (!isCapturing) captureImage()
        }

        binding.btnAutoCapture.setOnClickListener {
            autoCapturePending = !autoCapturePending
            binding.btnAutoCapture.alpha = if (autoCapturePending) 1.0f else 0.5f
            if (autoCapturePending) {
                Toast.makeText(this, "Auto-capture: Hold document steady", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .build()
                .also { it.setSurfaceProvider(binding.viewFinder.surfaceProvider) }

            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                .build()

            imageAnalyzer = ImageAnalysis.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .build()
                .also { analysis ->
                    analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                        analyzeFrame(imageProxy)
                    }
                }

            try {
                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview, imageCapture, imageAnalyzer
                )
                // Enable auto-focus
                val autoFocusPoint = MeteringPointFactory.getDefaultPointFactory()
                    .createPoint(0.5f, 0.5f)
                val action = FocusMeteringAction.Builder(autoFocusPoint, FocusMeteringAction.FLAG_AF)
                    .setAutoCancelDuration(2, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                camera?.cameraControl?.startFocusAndMetering(action)
            } catch (e: Exception) {
                Log.e(TAG, "Camera bind failed", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeFrame(imageProxy: ImageProxy) {
        try {
            val bitmap = imageProxy.toBitmap() ?: run {
                imageProxy.close()
                return
            }
            val rotatedBitmap = BitmapUtils.rotateBitmap(bitmap, imageProxy.imageInfo.rotationDegrees.toFloat())
            val corners = DocumentDetector.detectDocument(rotatedBitmap)

            runOnUiThread {
                if (corners != null) {
                    binding.overlayView.setCorners(corners, rotatedBitmap.width, rotatedBitmap.height)
                    binding.tvStatus.text = "Document detected — hold steady"
                    binding.tvStatus.setTextColor(Color.parseColor("#4CAF50"))
                    detectionStableCount++

                    if (autoCapturePending && detectionStableCount >= STABILITY_THRESHOLD && !isCapturing) {
                        triggerAutoCapture()
                    }
                } else {
                    binding.overlayView.clearOverlay()
                    binding.tvStatus.text = "Point camera at a document"
                    binding.tvStatus.setTextColor(Color.WHITE)
                    detectionStableCount = 0
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Analysis error", e)
        } finally {
            imageProxy.close()
        }
    }

    private fun triggerAutoCapture() {
        autoCapturePending = false
        runOnUiThread {
            binding.btnAutoCapture.alpha = 0.5f
            captureImage()
        }
    }

    private fun captureImage() {
        if (isCapturing) return
        isCapturing = true
        binding.btnCapture.isEnabled = false
        binding.flashOverlay.visibility = View.VISIBLE

        lifecycleScope.launch(Dispatchers.IO) {
            delay(80)
            withContext(Dispatchers.Main) { binding.flashOverlay.visibility = View.GONE }

            val imageCapture = imageCapture ?: run {
                isCapturing = false
                return@launch
            }

            val outputOptions = ImageCapture.OutputFileOptions.Builder(
                createTempFile("scan_", ".jpg", cacheDir)
            ).build()

            imageCapture.takePicture(
                outputOptions,
                ContextCompat.getMainExecutor(this@CameraActivity),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        val savedUri = outputFileResults.savedUri ?: return
                        processCapturedImage(savedUri.path ?: return)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.e(TAG, "Capture failed", exception)
                        isCapturing = false
                        binding.btnCapture.isEnabled = true
                        Toast.makeText(this@CameraActivity, "Capture failed. Try again.", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }

    private fun processCapturedImage(filePath: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val rawBitmap = BitmapFactory.decodeFile(filePath)
                    ?: throw Exception("Failed to decode captured image")

                // Auto-detect and crop document
                val processedBitmap = ImageProcessor.processDocument(rawBitmap)

                // Save to repository
                val docId = repository.saveDocument(processedBitmap)

                withContext(Dispatchers.Main) {
                    isCapturing = false
                    binding.btnCapture.isEnabled = true

                    // Open review screen
                    val intent = Intent(this@CameraActivity, ReviewActivity::class.java).apply {
                        putExtra(ReviewActivity.EXTRA_DOCUMENT_ID, docId)
                        putExtra(ReviewActivity.EXTRA_FROM_CAMERA, true)
                    }
                    startActivity(intent)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Processing failed", e)
                withContext(Dispatchers.Main) {
                    isCapturing = false
                    binding.btnCapture.isEnabled = true
                    Toast.makeText(this@CameraActivity, "Processing failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun ImageProxy.toBitmap(): Bitmap? {
        return try {
            val yBuffer = planes[0].buffer
            val uBuffer = planes[1].buffer
            val vBuffer = planes[2].buffer
            val ySize = yBuffer.remaining()
            val uSize = uBuffer.remaining()
            val vSize = vBuffer.remaining()
            val nv21 = ByteArray(ySize + uSize + vSize)
            yBuffer.get(nv21, 0, ySize)
            vBuffer.get(nv21, ySize, vSize)
            uBuffer.get(nv21, ySize + vSize, uSize)
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val out = ByteArrayOutputStream()
            yuvImage.compressToJpeg(Rect(0, 0, width, height), 85, out)
            val bytes = out.toByteArray()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}
