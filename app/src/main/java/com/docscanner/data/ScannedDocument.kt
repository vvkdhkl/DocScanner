package com.docscanner.data

data class ScannedDocument(
    val id: String,
    val name: String,
    val filePath: String,
    val thumbnailPath: String,
    val timestamp: Long,
    val pageCount: Int = 1
)
