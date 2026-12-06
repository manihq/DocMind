package com.manihq.docmind.data.storage

import android.content.Context
import java.io.File

/**
 * App-private document storage (internal storage, not accessible to other apps, excluded from backups).
 * Paths stored in the database are always inside [documentsDir]; anything else is rejected on delete.
 */
class FileStorage(context: Context) {
    val documentsDir: File = File(context.filesDir, "documents").apply { mkdirs() }

    fun newFile(documentId: String, extension: String): File = File(documentsDir, "$documentId.${extension.lowercase()}")

    fun delete(path: String): Boolean {
        val file = File(path).canonicalFile
        if (!file.path.startsWith(documentsDir.canonicalPath)) return false
        return !file.exists() || file.delete()
    }

    fun deleteAll() {
        documentsDir.listFiles()?.forEach { it.delete() }
    }

    fun totalBytes(): Long = documentsDir.listFiles()?.sumOf { it.length() } ?: 0L
}
