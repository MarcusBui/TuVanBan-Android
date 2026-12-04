package vn.tuvanban

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Một mục kiểm tra nhận diện: nhãn + đạt/không + chi tiết tiếng Việt. */
data class OcrCheck(val label: String, val ok: Boolean, val detail: String)

/**
 * Chẩn đoán nhanh các bộ phận nhận diện (OCR) trên máy này — để lần sau
 * nhận diện lỗi là biết ngay nguyên nhân thật (model mất? Tesseract không
 * chạy? thiếu Play Services? PdfBox lỗi?), khỏi phải đoán.
 *
 * Không ném lỗi: mỗi mục kiểm tra đều bắt lỗi riêng, mục nào lỗi cũng hiện
 * rõ lý do. Chạy trên Dispatchers.IO (có khởi tạo engine + đọc file).
 */
suspend fun runOcrDiagnostics(context: Context): List<OcrCheck> = withContext(Dispatchers.IO) {
    val app = context.applicationContext
    val out = mutableListOf<OcrCheck>()

    // 1. File model Tesseract — kiểm tra TRƯỚC khi gọi prepare() (prepare sẽ
    // tự khôi phục model từ asset gói trong app nên phải đo trước).
    val tess = TesseractOcrEngine(app)
    val (modelStatus, modelDetail) = try {
        tess.modelStatus()
    } catch (e: Throwable) {
        TessModelStatus.INVALID to "Không kiểm tra được file model (${e.message ?: "lỗi không rõ"})"
    }
    out.add(
        OcrCheck(
            "Model OCR tiếng Việt (vie.traineddata)",
            modelStatus == TessModelStatus.OK,
            modelDetail,
        ),
    )

    // 2. Tesseract — prepare() kiểm tra đủ: model (copy từ asset nếu thiếu)
    // + init thử engine. Lỗi ở đây đã là câu tiếng Việt rõ nghĩa.
    val tessResult = try {
        tess.prepare(app)
        val restored = modelStatus != TessModelStatus.OK &&
            runCatching { tess.modelStatus().first }.getOrNull() == TessModelStatus.OK
        OcrCheck(
            "Tesseract (engine OCR chính)",
            true,
            "Khởi động được" + if (restored) " — model đã khôi phục từ bản gói trong app" else "",
        )
    } catch (e: Throwable) {
        OcrCheck("Tesseract (engine OCR chính)", false, shortReason(e))
    }
    out.add(tessResult)
    // Cập nhật lại mục model nếu prepare() vừa khôi phục nó.
    if (tessResult.ok && modelStatus != TessModelStatus.OK &&
        runCatching { tess.modelStatus().first }.getOrNull() == TessModelStatus.OK
    ) {
        out[0] = out[0].copy(
            ok = true,
            detail = "$modelDetail → đã khôi phục từ bản gói trong app, giờ đã đúng",
        )
    }

    // 3. Google Play Services (điều kiện để dùng ML Kit dự phòng).
    val playResult = try {
        val code = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app)
        if (code == ConnectionResult.SUCCESS) {
            OcrCheck("Google Play Services", true, "Đã cài, phiên bản tương thích")
        } else {
            OcrCheck("Google Play Services", false, playServicesReason(code))
        }
    } catch (e: Throwable) {
        OcrCheck("Google Play Services", false, "Không kiểm tra được (${shortReason(e)})")
    }
    out.add(playResult)

    // 4. ML Kit (dự phòng) — chỉ sẵn sàng khi có Play Services; model của nó
    // (~20 MB) do Play Services tự tải lần đầu khi OCR (không có API công khai
    // để kiểm tra model đã tải hay chưa nên chỉ báo trạng thái sẵn sàng).
    out.add(
        if (playResult.ok) {
            OcrCheck(
                "ML Kit (engine dự phòng)",
                true,
                "Sẵn sàng — model sẽ tự tải lần đầu khi OCR (cần mạng lần đó)",
            )
        } else {
            OcrCheck("ML Kit (engine dự phòng)", false, "Không dùng được vì thiếu Play Services")
        },
    )

    // 5. PdfBox (trích text layer PDF).
    out.add(
        try {
            PdfBoxTextExtractor.ensurePdfBox(app)
            OcrCheck("PdfBox (trích text trong PDF)", true, "Khởi động được")
        } catch (e: Throwable) {
            OcrCheck("PdfBox (trích text trong PDF)", false, shortReason(e))
        },
    )

    out
}

private fun playServicesReason(code: Int): String = when (code) {
    ConnectionResult.SERVICE_MISSING -> "Chưa cài Google Play Services trên máy này"
    ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED -> "Play Services đã cũ, cần cập nhật"
    ConnectionResult.SERVICE_DISABLED -> "Play Services đang bị tắt"
    ConnectionResult.SERVICE_INVALID -> "Play Services không hợp lệ trên máy này"
    else -> "Không dùng được (mã lỗi $code)"
}

/** Lý do ngắn, gọn cho chẩn đoán — cắt message dài, không để mã thô đứng một mình. */
private fun shortReason(e: Throwable): String {
    val m = (e.message ?: "").trim()
    if (m.isEmpty()) return "Lỗi không rõ (${e.javaClass.simpleName})"
    return m.take(160)
}

// ---------------------------------------------------------------------------
// Thử nhận diện trên file thật, từng bước
// ---------------------------------------------------------------------------

/** Một bước của quá trình thử nhận diện: nhãn + đạt/không + chi tiết tiếng Việt. */
data class OcrProbeStep(val label: String, val ok: Boolean, val detail: String)

/** Ngưỡng chữ để coi là "có text" — giống Extractor.MIN_LETTERS. */
private const val PROBE_MIN_LETTERS = 20

/**
 * Chạy pipeline nhận diện từng bước trên 1 file PDF thật, không ném lỗi:
 * mỗi bước tự bắt lỗi riêng và ghi rõ lý do. Khác với kiểm tra init ở
 * trên (chỉ hỏi "engine có khởi động được không"), đây là CHẠY OCR THẬT
 * nên mới bắt được lỗi lúc chạy (mở file hỏng, render trang lỗi, model
 * ML Kit chưa tải...). Thứ tự giống hệt Extractor: text layer → OCR
 * Tesseract → OCR ML Kit (chỉ khi Tesseract lỗi).
 *
 * `forceOcr = true` (ép OCR): BỎ QUA text layer dù layer đủ chữ, chạy
 * thẳng Tesseract → ML Kit. Dùng khi text layer đủ chữ mà nhận diện thật
 * vẫn lỗi (vd NQ 04/2025: probe thường dừng ở layer nên không kiểm tra
 * được OCR có chạy được trên file không, và mã lỗi p5.* là của engine
 * nào) — ép OCR mới thấy từng engine chạy thật ra sao.
 *
 * File PDF ký số (.signed.pdf) mở như PDF thường (chữ ký chỉ là dải byte
 * đính kèm, PdfBox/PdfRenderer đều đọc được) nên không xử lý riêng.
 */
suspend fun runOcrProbe(
    context: Context,
    file: File,
    name: String,
    forceOcr: Boolean = false,
): List<OcrProbeStep> =
    withContext(Dispatchers.Default) {
        val app = context.applicationContext
        val out = mutableListOf<OcrProbeStep>()
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext != "pdf") {
            out.add(OcrProbeStep("Thử nhận diện", false, "Chỉ thử được file PDF."))
            return@withContext out
        }

        // Bước 0 — file có đọc được không (copy hỏng / 0 byte là lỗi hay
        // gặp mà trước đây rơi vào message chung).
        if (!file.exists()) {
            out.add(OcrProbeStep("File đính kèm", false, "Không tìm thấy file trên máy."))
            return@withContext out
        }
        if (file.length() == 0L) {
            out.add(
                OcrProbeStep(
                    "File đính kèm",
                    false,
                    "File trống (0 byte) nên không đọc được. Hãy kiểm tra file còn mở được không.",
                ),
            )
            return@withContext out
        }
        val pageCount = try {
            PdfBoxTextExtractor(app).pageCount(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            0
        }
        val idx = if (pageCount > 1) listOf(0, pageCount - 1) else listOf(0)
        val pageText = if (pageCount > 0) ", $pageCount trang" else ""
        out.add(OcrProbeStep("File đính kèm", true, "$name — ${file.length()} byte$pageText"))

        // Bước 1 — text layer trong PDF.
        var layerUsable = false
        val layerStep = try {
            val extractor = PdfBoxTextExtractor(app)
            when (val res = extractor.extractPages(file, idx)) {
                is PdfExtractResult.Text -> {
                    val letters = res.letterCount
                    when {
                        letters >= PROBE_MIN_LETTERS && !isGarbageTextLayer(res.fullText) -> {
                            if (forceOcr) {
                                // Ép OCR: layer đủ dùng nhưng vẫn bỏ qua để
                                // kiểm tra OCR thật trên file này.
                                OcrProbeStep(
                                    "Text layer trong PDF",
                                    true,
                                    "Trích được $letters ký tự chữ/số — đang ép OCR nên bỏ qua layer, sẽ OCR lại." + preview(res.fullText),
                                )
                            } else {
                                layerUsable = true
                                OcrProbeStep(
                                    "Text layer trong PDF",
                                    true,
                                    "Trích được $letters ký tự chữ/số, dùng luôn không cần OCR." + preview(res.fullText),
                                )
                            }
                        }
                        letters < PROBE_MIN_LETTERS -> OcrProbeStep(
                            "Text layer trong PDF",
                            false,
                            "Chỉ trích được $letters ký tự — file scan hoặc layer trống, cần OCR lại.",
                        )
                        else -> OcrProbeStep(
                            "Text layer trong PDF",
                            false,
                            "Trích được $letters ký tự nhưng là layer rác (nhiều ký tự lạ), cần OCR lại.",
                        )
                    }
                }
                is PdfExtractResult.Error -> OcrProbeStep(
                    "Text layer trong PDF",
                    false,
                    "Không trích được layer (${res.message}) — sẽ OCR lại.",
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            OcrProbeStep("Text layer trong PDF", false, "Không trích được layer (${translateOcrReason(e)}) — sẽ OCR lại.")
        }
        out.add(layerStep)
        if (layerUsable) {
            out.add(OcrProbeStep("OCR bằng Tesseract", true, "Không cần — text layer đã đủ, không OCR."))
            out.add(OcrProbeStep("OCR bằng ML Kit", true, "Không cần — text layer đã đủ, không OCR."))
            return@withContext out
        }

        // Bước 2 — OCR bằng Tesseract (trang đầu + trang cuối, giống Extractor).
        val tessStep = try {
            val engine = TesseractOcrEngine(app)
            engine.prepare(app)
            var text = engine.ocrPages(file, idx)
            if (pageCount >= 3 && text.count { it.isLetterOrDigit() } < 40) {
                text += "\n" + engine.ocrPages(file, listOf(1))
            }
            val letters = text.count { it.isLetterOrDigit() }
            if (letters < PROBE_MIN_LETTERS) {
                OcrProbeStep(
                    "OCR bằng Tesseract",
                    false,
                    "Chạy được nhưng chỉ đọc được $letters ký tự — trang quá mờ hoặc không phải văn bản in.",
                )
            } else {
                OcrProbeStep("OCR bằng Tesseract", true, "Đọc được $letters ký tự." + preview(text))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            OcrProbeStep("OCR bằng Tesseract", false, translateOcrReason(e))
        }
        out.add(tessStep)
        if (tessStep.ok) {
            out.add(OcrProbeStep("OCR bằng ML Kit", true, "Không cần — Tesseract đã đọc được."))
            return@withContext out
        }

        // Bước 3 — OCR bằng ML Kit (dự phòng, chỉ khi Tesseract lỗi).
        val mlkit = OcrEngines.mlKit(app)
        val mlStep = if (!mlkit.isAvailable) {
            OcrProbeStep("OCR bằng ML Kit", false, "Không dùng được vì thiếu Play Services.")
        } else {
            try {
                mlkit.prepare(app)
                var text = mlkit.ocrPages(file, idx)
                if (pageCount >= 3 && text.count { it.isLetterOrDigit() } < 40) {
                    text += "\n" + mlkit.ocrPages(file, listOf(1))
                }
                val letters = text.count { it.isLetterOrDigit() }
                if (letters < PROBE_MIN_LETTERS) {
                    OcrProbeStep(
                        "OCR bằng ML Kit",
                        false,
                        "Chạy được nhưng chỉ đọc được $letters ký tự — trang quá mờ hoặc không phải văn bản in.",
                    )
                } else {
                    OcrProbeStep("OCR bằng ML Kit", true, "Đọc được $letters ký tự." + preview(text))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                OcrProbeStep("OCR bằng ML Kit", false, translateOcrReason(e))
            }
        }
        out.add(mlStep)
        out
    }

/** Đoạn đầu của text đọc được — để đối chiếu nhanh là OCR có đọc đúng không. */
private fun preview(text: String): String {
    val oneLine = text.replace(Regex("\\s+"), " ").trim()
    if (oneLine.isEmpty()) return ""
    return "\nĐọc được: “${oneLine.take(120)}${if (oneLine.length > 120) "…" else ""}”"
}
