package vn.tuvanban

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlinx.coroutines.CancellationException

/** Một trang PDF đã trích text (pageIndex 0-based). */
data class PdfPageText(val pageIndex: Int, val text: String)

/** Kết quả trích text PDF, để Extractor quyết định có cần OCR không. */
sealed class PdfExtractResult {
    /** Trích được text (có thể ít — caller kiểm tra letterCount). */
    data class Text(val pages: List<PdfPageText>, val pageCount: Int) : PdfExtractResult() {
        val fullText: String get() = pages.joinToString("\n") { it.text }
        val letterCount: Int get() = fullText.count { it.isLetterOrDigit() }
    }

    /** File không mở được / không phải PDF hợp lệ. */
    data class Error(val message: String) : PdfExtractResult()
}

interface PdfTextExtractor {
    /** Trích text của các trang chỉ định (0-based), đã làm sạch. */
    fun extractPages(file: File, indices: List<Int>): PdfExtractResult
    fun pageCount(file: File): Int
}

/**
 * Trích text PDF bằng PdfBox-Android (com.tom-roush:pdfbox-android:2.0.27.0,
 * Apache-2.0, Java thuần, không kèm .so OCR nên gọn hơn ML Kit rất nhiều) —
 * port từ Law Viewer (PdfText.kt).
 *
 * KHÔNG dùng android.graphics.pdf.PdfRenderer để trích text: PdfRenderer chỉ
 * render trang thành bitmap, không có API lấy text layer — bản Tủ văn bản cũ
 * phải OCR cả trang chỉ để lấy vài dòng metadata, vừa chậm vừa sai dấu.
 * PdfRenderer chỉ còn dùng ở engine OCR để render trang scan thành bitmap
 * cho Tesseract/ML Kit, đúng vai trò của nó.
 *
 * Khác Law Viewer: Law Viewer trích HẾT các trang (để hiển thị toàn văn);
 * Tủ văn bản chỉ cần trang đầu + trang cuối (số/ngày/tiêu đề/cơ quan +
 * người ký) nên chỉ trích đúng các trang được chỉ định — file vài trăm
 * trang cũng không phải trích hết.
 *
 * Trích layer là best-effort: lỗi nào (kể cả Error của thư viện) cũng trả
 * [PdfExtractResult.Error] để caller rớt về OCR như cũ, KHÔNG được làm
 * chết cả quá trình nhận diện — khác Law Viewer chỉ bắt Exception.
 */
class PdfBoxTextExtractor(private val context: Context) : PdfTextExtractor {

    init {
        // Bắt buộc gọi 1 lần trước khi dùng PDFBox trên Android.
        ensurePdfBox(context)
    }

    override fun pageCount(file: File): Int {
        return try {
            ensurePdfBox(context)
            PDDocument.load(file).use { it.numberOfPages }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            0
        }
    }

    override fun extractPages(file: File, indices: List<Int>): PdfExtractResult {
        return try {
            ensurePdfBox(context)
            PDDocument.load(file).use { doc ->
                val pages = mutableListOf<PdfPageText>()
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                    lineSeparator = "\n"
                }
                for (i in indices) {
                    if (i < 0 || i >= doc.numberOfPages) continue
                    // PDFTextStripper dùng số trang 1-based.
                    stripper.startPage = i + 1
                    stripper.endPage = i + 1
                    val t = try {
                        // Sửa lỗi trích text tiếng Việt ngay lúc trích để
                        // parse nhận đúng chữ ngay từ đầu (xem TextClean.kt):
                        // "Hiê• u" → "Hiệu", "v ề" → "về".
                        cleanExtractedText(stripper.getText(doc))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        ""
                    }
                    pages.add(PdfPageText(i, t))
                }
                PdfExtractResult.Text(pages, doc.numberOfPages)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            PdfExtractResult.Error(e.message ?: "Không mở được file PDF.")
        }
    }

    companion object {
        @Volatile
        private var pdfBoxReady = false

        /** PdfBox-Android bắt buộc init 1 lần trước khi dùng. */
        @Synchronized
        fun ensurePdfBox(context: Context) {
            if (!pdfBoxReady) {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxReady = true
            }
        }
    }
}
