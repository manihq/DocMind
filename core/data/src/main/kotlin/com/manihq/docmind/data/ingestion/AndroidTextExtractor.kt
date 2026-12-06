package com.manihq.docmind.data.ingestion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.manihq.docmind.domain.ingestion.ExtractionResult
import com.manihq.docmind.domain.ingestion.HybridPdfExtractor
import com.manihq.docmind.domain.ingestion.PdfPageSource
import com.manihq.docmind.domain.ingestion.RawPage
import com.manihq.docmind.domain.ingestion.TextExtractor
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.DocException
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlin.coroutines.coroutineContext

/**
 * On-device text extraction for every supported type. Nothing here leaves the device.
 * - PDF: PdfBox text layer per page; pages without usable text are rendered with PdfRenderer and OCR'd with ML Kit.
 * - Images: ML Kit Latin text recognition.
 * - TXT: decoded as UTF-8 (BOM-aware), falling back to ISO-8859-1 for legacy files.
 */
class AndroidTextExtractor(private val context: Context) : TextExtractor {

    private val recognizer: TextRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val hybrid = HybridPdfExtractor()

    override suspend fun extract(document: Document, onProgress: suspend (Int, Int) -> Unit): ExtractionResult = withContext(Dispatchers.IO) {
        val file = File(document.filePath)
        if (!file.exists()) throw DocException(DocError.Io("The document file is missing."))
        when (document.type) {
            DocumentType.TEXT -> {
                val text = readText(file)
                onProgress(1, 1)
                ExtractionResult(listOf(RawPage(1, text, usedOcr = false)), 1)
            }
            DocumentType.IMAGE -> {
                val image = InputImage.fromFilePath(context, Uri.fromFile(file))
                val text = recognizer.process(image).await().text
                onProgress(1, 1)
                ExtractionResult(listOf(RawPage(1, text, usedOcr = true)), 1)
            }
            DocumentType.PDF -> {
                PDFBoxResourceLoader.init(context)
                AndroidPdfPageSource(file, recognizer).use { source -> hybrid.extract(source, onProgress) }
            }
        }
    }

    private fun readText(file: File): String {
        val bytes = file.readBytes()
        val withoutBom = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) bytes.copyOfRange(3, bytes.size) else bytes
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(withoutBom)).toString()
        } catch (e: CharacterCodingException) {
            String(withoutBom, Charsets.ISO_8859_1)
        }
    }
}

/**
 * Page-by-page PDF access. PdfBox is opened with temp-file buffering so large PDFs aren't loaded into memory;
 * PdfRenderer renders one page at a time and each bitmap is recycled immediately after OCR.
 */
private class AndroidPdfPageSource(file: File, private val recognizer: TextRecognizer) : PdfPageSource {
    private val pdf: PDDocument = PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
    private val stripper = PDFTextStripper().apply { sortByPosition = true }
    private val descriptor: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private var renderer: PdfRenderer? = null

    private fun renderer(): PdfRenderer = renderer ?: PdfRenderer(descriptor).also { renderer = it }

    override val pageCount: Int = pdf.numberOfPages

    override fun textLayer(pageNumber: Int): String {
        stripper.startPage = pageNumber
        stripper.endPage = pageNumber
        return stripper.getText(pdf)
    }

    override suspend fun ocr(pageNumber: Int): String {
        coroutineContext.ensureActive()
        val bitmap = renderer().openPage(pageNumber - 1).use { page ->
            // ~2x scale gives ML Kit enough resolution for body text, capped to bound memory use.
            val scale = minOf(2f, MAX_RENDER_EDGE / maxOf(page.width, page.height).toFloat())
            val bmp = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
        return try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().text
        } finally {
            bitmap.recycle()
        }
    }

    override fun close() {
        runCatching { renderer?.close() }
        runCatching { descriptor.close() }
        runCatching { pdf.close() }
    }

    companion object {
        const val MAX_RENDER_EDGE = 2400f
    }
}
