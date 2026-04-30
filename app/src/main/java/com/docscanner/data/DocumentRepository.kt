package com.docscanner.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

class DocumentRepository(private val context: Context) {

    private val docsDir: File get() {
        val dir = File(context.getExternalFilesDir(null), "DocScanner")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private val indexFile: File get() = File(docsDir, "index.json")

    suspend fun saveDocument(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val timestamp = System.currentTimeMillis()
        val dateStr = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date(timestamp))
        val name = "Scan_$dateStr"

        // Save full image
        val imageFile = File(docsDir, "$id.jpg")
        FileOutputStream(imageFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }

        // Save thumbnail (max 400px)
        val thumbFile = File(docsDir, "${id}_thumb.jpg")
        val thumb = createThumbnail(bitmap, 400)
        FileOutputStream(thumbFile).use { out ->
            thumb.compress(Bitmap.CompressFormat.JPEG, 75, out)
        }

        val doc = ScannedDocument(
            id = id,
            name = name,
            filePath = imageFile.absolutePath,
            thumbnailPath = thumbFile.absolutePath,
            timestamp = timestamp
        )
        saveToIndex(doc)
        id
    }

    suspend fun getAllDocuments(): List<ScannedDocument> = withContext(Dispatchers.IO) {
        loadIndex().sortedByDescending { it.timestamp }
    }

    suspend fun getDocument(id: String): ScannedDocument? = withContext(Dispatchers.IO) {
        loadIndex().find { it.id == id }
    }

    suspend fun loadBitmap(id: String): Bitmap? = withContext(Dispatchers.IO) {
        val doc = getDocument(id) ?: return@withContext null
        BitmapFactory.decodeFile(doc.filePath)
    }

    suspend fun deleteDocument(doc: ScannedDocument) = withContext(Dispatchers.IO) {
        File(doc.filePath).delete()
        File(doc.thumbnailPath).delete()
        val all = loadIndex().filter { it.id != doc.id }
        writeIndex(all)
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        val all = loadIndex()
        all.forEach {
            File(it.filePath).delete()
            File(it.thumbnailPath).delete()
        }
        writeIndex(emptyList())
    }

    suspend fun saveBitmapToGallery(bitmap: Bitmap, name: String): android.net.Uri? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val contentValues = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "$name.jpg")
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + File.separator + "DocScanner")
                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val imageUri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
        
        imageUri?.let { uri ->
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    contentValues.clear()
                    contentValues.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, contentValues, null, null)
                }
                uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                null
            }
        }
    }

    suspend fun saveBitmapToCache(bitmap: Bitmap, fileName: String): File? = withContext(Dispatchers.IO) {
        try {
            val file = File(context.cacheDir, fileName)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            file
        } catch (e: Exception) {
            null
        }
    }

    private fun createThumbnail(bitmap: Bitmap, maxSize: Int): Bitmap {
        val ratio = minOf(maxSize.toFloat() / bitmap.width, maxSize.toFloat() / bitmap.height)
        val w = (bitmap.width * ratio).toInt()
        val h = (bitmap.height * ratio).toInt()
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun loadIndex(): List<ScannedDocument> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val json = indexFile.readText()
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                ScannedDocument(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    filePath = obj.getString("filePath"),
                    thumbnailPath = obj.getString("thumbnailPath"),
                    timestamp = obj.getLong("timestamp"),
                    pageCount = obj.optInt("pageCount", 1)
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveToIndex(doc: ScannedDocument) {
        val all = loadIndex().toMutableList()
        all.add(doc)
        writeIndex(all)
    }

    private fun writeIndex(docs: List<ScannedDocument>) {
        val arr = JSONArray()
        docs.forEach { doc ->
            arr.put(JSONObject().apply {
                put("id", doc.id)
                put("name", doc.name)
                put("filePath", doc.filePath)
                put("thumbnailPath", doc.thumbnailPath)
                put("timestamp", doc.timestamp)
                put("pageCount", doc.pageCount)
            })
        }
        indexFile.writeText(arr.toString())
    }
}
