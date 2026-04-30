package com.docscanner

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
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
import com.docscanner.processor.Stitcher
import kotlinx.coroutines.Dispatchers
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

    // Scanning state
    private var isScanning = false
    private val scannedFrames = mutableListOf<Bitmap>()
    private var lastFrameTimestamp = 0L
    private val frameIntervalMs = 500L // Collect a frame every 500ms during scan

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
            toggleScanning()
        }

        binding.btnAutoCapture.visibility = View.GONE // Disable auto-capture for stitching mode
    }

    private fun toggleScanning() {
        if (!isScanning) {
            startScanning()
        } else {
            stopScanningAndProcess()
        }
    }

    private fun startScanning() {
        isScanning = true
        scannedFrames.clear()
        // No ic_stop, use ic_camera_shutter or just change alpha/color
        binding.btnCapture.alpha = 0.5f 
        binding.tvStatus.text = "Scanning... Move slowly down the page"
        binding.tvStatus.setTextColor(Color.YELLOW)
    }

    private fun stopScanningAndProcess() {
        isScanning = false
        binding.btnCapture.isEnabled = false
        binding.btnCapture.alpha = 1.0f
        binding.tvStatus.text = "Stitching frames..."
        
        if (scannedFrames.isEmpty()) {
            resetUI()
            Toast.makeText(this, "No frames collected", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch(Dispatchers.Default) {
            try {
                val stitchedBitmap = Stitcher.stitchVertically(scannedFrames)
                val processedBitmap = ImageProcessor.autoEnhance(stitchedBitmap)
                val docId = repository.saveDocument(processedBitmap)

                withContext(Dispatchers.Main) {
                    val intent = Intent(this@CameraActivity, ReviewActivity::class.java).apply {
                        putExtra(ReviewActivity.EXTRA_DOCUMENT_ID, docId)
                        putExtra(ReviewActivity.EXTRA_FROM_CAMERA, true)
                    }
                    startActivity(intent)
                    resetUI()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Stitching failed", e)
                withContext(Dispatchers.Main) {
                    resetUI()
                    Toast.makeText(this@CameraActivity, "Stitching failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun resetUI() {
        binding.btnCapture.isEnabled = true
        binding.btnCapture.setImageResource(R.drawable.ic_camera_shutter)
        binding.tvStatus.text = "Point camera at a document"
        binding.tvStatus.setTextColor(Color.WHITE)
        scannedFrames.clear()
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
                val autoFocusPoint = binding.viewFinder.meteringPointFactory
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
            
            if (isScanning) {
                val currentTime = System.currentTimeMillis()
                if (currentTime - lastFrameTimestamp >= frameIntervalMs) {
                    // Detect if there's content or just white space
                    // For now, we collect everything if scanning is active
                    // Ideally, we'd use DocumentDetector.detectDocument(rotatedBitmap) 
                    // and check if it's "mostly empty" or "end of page"
                    
                    val corners = DocumentDetector.detectDocument(rotatedBitmap)
                    if (corners != null) {
                        // Crop/Perspective correct before adding to list for better stitching
                        val corrected = ImageProcessor.perspectiveCorrect(rotatedBitmap, corners)
                        scannedFrames.add(corrected)
                        lastFrameTimestamp = currentTime
                        
                        runOnUiThread {
                            binding.tvStatus.text = "Scanned ${scannedFrames.size} parts..."
                        }
                    }
                }
            } else {
                val corners = DocumentDetector.detectDocument(rotatedBitmap)
                runOnUiThread {
                    if (corners != null) {
                        binding.overlayView.setCorners(corners, rotatedBitmap.width, rotatedBitmap.height)
                        binding.tvStatus.text = "Document detected — Press capture to scan"
                        binding.tvStatus.setTextColor(Color.parseColor("#4CAF50"))
                    } else {
                        binding.overlayView.clearOverlay()
                        binding.tvStatus.text = "Point camera at a document"
                        binding.tvStatus.setTextColor(Color.WHITE)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Analysis error", e)
        } finally {
            imageProxy.close()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        scannedFrames.forEach { it.recycle() }
        scannedFrames.clear()
    }
}
