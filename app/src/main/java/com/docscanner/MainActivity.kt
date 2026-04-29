package com.docscanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.docscanner.adapter.ScannedDocAdapter
import com.docscanner.data.DocumentRepository
import com.docscanner.databinding.ActivityMainBinding
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: ScannedDocAdapter
    private val repository by lazy { DocumentRepository(this) }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val cameraGranted = permissions[Manifest.permission.CAMERA] == true
        if (cameraGranted) {
            openCamera()
        } else {
            Snackbar.make(binding.root, "Camera permission is required to scan documents", Snackbar.LENGTH_LONG).show()
        }
    }

    private val cameraActivityLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            loadDocuments()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)

        setupRecyclerView()
        setupFab()
        loadDocuments()
    }

    override fun onResume() {
        super.onResume()
        loadDocuments()
    }

    private fun setupRecyclerView() {
        adapter = ScannedDocAdapter(
            onItemClick = { doc ->
                val intent = Intent(this, ReviewActivity::class.java).apply {
                    putExtra(ReviewActivity.EXTRA_DOCUMENT_ID, doc.id)
                }
                startActivity(intent)
            },
            onItemLongClick = { doc ->
                AlertDialog.Builder(this)
                    .setTitle("Delete Document")
                    .setMessage("Delete \"${doc.name}\"?")
                    .setPositiveButton("Delete") { _, _ ->
                        lifecycleScope.launch {
                            repository.deleteDocument(doc)
                            loadDocuments()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )

        binding.recyclerView.layoutManager = GridLayoutManager(this, 2)
        binding.recyclerView.adapter = adapter
    }

    private fun setupFab() {
        binding.fabScan.setOnClickListener {
            checkPermissionsAndOpenCamera()
        }
    }

    private fun checkPermissionsAndOpenCamera() {
        val cameraPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
        if (cameraPermission == PackageManager.PERMISSION_GRANTED) {
            openCamera()
        } else {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
    }

    private fun openCamera() {
        val intent = Intent(this, CameraActivity::class.java)
        cameraActivityLauncher.launch(intent)
    }

    private fun loadDocuments() {
        lifecycleScope.launch {
            val documents = repository.getAllDocuments()
            adapter.submitList(documents)
            binding.emptyState.visibility = if (documents.isEmpty()) View.VISIBLE else View.GONE
            binding.recyclerView.visibility = if (documents.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_clear_all -> {
                AlertDialog.Builder(this)
                    .setTitle("Clear All Documents")
                    .setMessage("This will permanently delete all scanned documents.")
                    .setPositiveButton("Clear All") { _, _ ->
                        lifecycleScope.launch {
                            repository.deleteAll()
                            loadDocuments()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
