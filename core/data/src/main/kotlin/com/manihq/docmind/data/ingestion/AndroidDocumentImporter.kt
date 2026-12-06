package com.manihq.docmind.data.ingestion

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.ImportCandidate
import com.manihq.docmind.domain.model.SupportedFormats
import com.manihq.docmind.domain.repository.DocumentImporter
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.ImportResult
import com.manihq.docmind.domain.util.Clock
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.IdGenerator
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

class AndroidDocumentImporter(
    private val resolver: ContentResolver,
    private val files: FileStorage,
    private val repository: DocumentRepository,
    private val ids: IdGenerator,
    private val clock: Clock,
) : DocumentImporter {

    override suspend fun import(sourceUri: String): Outcome<ImportResult> = withContext(Dispatchers.IO) {
        val uri = Uri.parse(sourceUri)
        val candidate = try {
            describe(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Couldn't read picked file metadata")
            return@withContext Outcome.Failure(DocError.Io(cause = e))
        }
        val type = SupportedFormats.typeOf(candidate.mimeType, candidate.displayName)
            ?: return@withContext Outcome.Failure(DocError.Unsupported())
        if (candidate.sizeBytes > SupportedFormats.MAX_FILE_BYTES) return@withContext Outcome.Failure(DocError.TooLarge())

        val id = ids.newId()
        val extension = candidate.displayName.substringAfterLast('.', "").ifBlank { defaultExtension(candidate.mimeType) }
        val target = files.newFile(id, extension)
        val hash = try {
            copyAndHash(uri, target)
        } catch (e: CancellationException) {
            target.delete(); throw e
        } catch (e: DocTooLargeException) {
            target.delete(); return@withContext Outcome.Failure(DocError.TooLarge())
        } catch (e: Exception) {
            target.delete()
            Timber.w(e, "Copy failed")
            return@withContext Outcome.Failure(DocError.Io(cause = e))
        }

        repository.findByHash(hash)?.let { existing ->
            target.delete()
            return@withContext Outcome.Success(ImportResult(existing, isDuplicate = true))
        }

        val now = clock.now()
        val document = Document(
            id = id,
            name = candidate.displayName.substringBeforeLast('.').ifBlank { candidate.displayName }.take(120),
            filePath = target.absolutePath,
            mimeType = candidate.mimeType,
            type = type,
            sizeBytes = target.length(),
            pageCount = 0,
            status = DocumentStatus.IMPORTED,
            progress = 0f,
            errorMessage = null,
            isFavorite = false,
            contentHash = hash,
            importedAt = now,
            updatedAt = now,
            lastOpenedAt = null,
        )
        when (val inserted = repository.insert(document)) {
            is Outcome.Success -> Outcome.Success(ImportResult(inserted.value, isDuplicate = false))
            is Outcome.Failure -> { target.delete(); inserted }
        }
    }

    private fun describe(uri: Uri): ImportCandidate {
        var name = uri.lastPathSegment ?: "Document"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { cursor.getString(it) }?.let { name = it }
                cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let { size = cursor.getLong(it) }
            }
        }
        return ImportCandidate(name, resolver.getType(uri) ?: "application/octet-stream", size)
    }

    /** Streams the file into app storage while computing SHA-256, so large files are never held in memory. */
    private fun copyAndHash(uri: Uri, target: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = resolver.openInputStream(uri) ?: error("No input stream")
        var total = 0L
        input.use { stream ->
            target.outputStream().use { out ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > SupportedFormats.MAX_FILE_BYTES) throw DocTooLargeException()
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun defaultExtension(mime: String) = when (mime) {
        "application/pdf" -> "pdf"
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        else -> "txt"
    }

    private class DocTooLargeException : Exception()
}
