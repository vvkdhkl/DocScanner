package com.docscanner

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.docscanner.data.DocumentRepository
import com.docscanner.data.ScannedDocument
import com.docscanner.databinding.ActivityReviewBinding
import com.docscanner.processor.ImageProcessor
import com.docscanner.utils.PdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ReviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReviewBinding
    private lateinit var repository: DocumentRepository
    private var currentDocument: ScannedDocument? = null
    private var currentBitmap: Bitmap? = null
    private var documentId: String = ""
    private var fromCamera = false

    // Filter state
    private var currentFilter = ImageProcessor.Filter.ORIGINAL
    private var rotationAngle = 0f

    companion object {
        const val EXTRA_DOCUMENT_ID = "extra_document_id"
        const val EXTRA_FROM_CAMERA = "extra_from_camera"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = DocumentRepository(this)
        documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID) ?: ""
        fromCamera = intent.getBooleanExtra(EXTRA_FROM_CAMERA, false)

        setupToolbar()
        setupFilterButtons()
        setupActionButtons()
        loadDocument()
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun setupFilterButtons() {
        val filterButtons = mapOf(
            binding.btnFilterOriginal to ImageProcessor.Filter.ORIGINAL,
            binding.btnFilterGrayscale to ImageProcessor.Filter.GRAYSCALE,
            binding.btnFilterBlackWhite to ImageProcessor.Filter.BLACK_WHITE,
            binding.btnFilterEnhanced to ImageProcessor.Filter.ENHANCED
        )

        filterButtons.forEach { (btn, filter) ->
            btn.setOnClickListener {
                currentFilter = filter
                applyFilterToCurrentBitmap()
                filterButtons.keys.forEach { it.isSelected = false }
                btn.isSelected = true
            }
        }

        // Set initial selection
        binding.btnFilterOriginal.isSelected = true
    }

    private fun setupActionButtons() {
        binding.btnRotate.setOnClickListener {
            rotationAngle = (rotationAngle + 90f) % 360f
            applyFilterToCurrentBitmap()
        }

        binding.btnRetake.setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }

        binding.btnSaveImage.setOnClickListener {
            saveAsImage()
        }

        binding.btnSavePdf.setOnClickListener {
            saveAsPdf()
        }

        binding.btnShare.setOnClickListener {
            shareDocument()
        }
    }

    private fun loadDocument() {
        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch(Dispatchers.IO) {
            currentDocument = repository.getDocument(documentId)
            val bitmap = repository.loadBitmap(documentId)
            withContext(Dispatchers.Main) {
                binding.progressBar.visibility = View.GONE
                if (bitmap != null) {
                    currentBitmap = bitmap
                    binding.imagePreview.setImageBitmap(bitmap)
                    binding.tvDocumentName.text = currentDocument?.name ?: "Scanned Document"
                } else {
                    Toast.makeText(this@ReviewActivity, "Failed to load document", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
        }
    }

    private fun applyFilterToCurrentBitmap() {
        val original = currentBitmap ?: return
        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch(Dispatchers.IO) {
            val filtered = ImageProcessor.applyFilter(original, currentFilter, rotationAngle)
            withContext(Dispatchers.Main) {
                binding.imagePreview.setImageBitmap(filtered)
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun getProcessedBitmap(): Bitmap? {
        val original = currentBitmap ?: return null
        return ImageProcessor.applyFilter(original, currentFilter, rotationAngle)
    }

    private fun saveAsImage() {
        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch(Dispatchers.IO) {
            val bitmap = getProcessedBitmap() ?: return@launch
            val uri = repository.saveBitmapToGallery(bitmap, currentDocument?.name ?: "scan")
            withContext(Dispatchers.Main) {
                binding.progressBar.visibility = View.GONE
                if (uri != null) {
                    Toast.makeText(this@ReviewActivity, "Saved to Gallery", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this@ReviewActivity, "Save failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun saveAsPdf() {
        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch(Dispatchers.IO) {
            val bitmap = getProcessedBitmap() ?: return@launch
            val pdfFile = PdfExporter.exportToPdf(
                this@ReviewActivity,
                listOf(bitmap),
                currentDocument?.name ?: "scan"
            )
            withContext(Dispatchers.Main) {
                binding.progressBar.visibility = View.GONE
                if (pdfFile != null) {
                    Toast.makeText(this@ReviewActivity, "PDF saved: ${pdfFile.name}", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this@ReviewActivity, "PDF export failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun shareDocument() {
        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch(Dispatchers.IO) {
            val bitmap = getProcessedBitmap() ?: return@launch
            val file = repository.saveBitmapToCache(bitmap, "share_${System.currentTimeMillis()}.jpg")
            withContext(Dispatchers.Main) {
                binding.progressBar.visibility = View.GONE
                if (file != null) {
                    val uri = FileProvider.getUriForFile(
                        this@ReviewActivity,
                        "${packageName}.fileprovider",
                        file
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Share Scan"))
                }
            }
        }
    }
}
