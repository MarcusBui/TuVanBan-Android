package vn.tuvanban

import kotlinx.serialization.Serializable
import java.security.SecureRandom
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Cùng định dạng JSON với bản máy tính (camelCase) để sao lưu/khôi phục qua lại được.
@Serializable
data class Doc(
    val id: String = "",
    val code: String = "",
    val title: String = "",
    val type: String = "",
    val field: String = "",
    val issuer: String = "",
    val signer: String = "",
    val position: String = "",
    val date: String = "", // ISO yyyy-MM-dd hoặc rỗng
    val note: String = "",
    val starred: Boolean = false,
    val frequent: Boolean = false,
    val hasFile: Boolean = false,
    val fileName: String? = null,
    val fileType: String? = null,
    val updatedAt: String = "",
    val deletedAt: String? = null,
)

@Serializable
data class Relation(
    val id: String = "",
    val from: String = "",
    val to: String = "",
    val type: String = "related",
    val createdAt: String = "",
)

@Serializable
data class Data(
    val docs: List<Doc> = emptyList(),
    val trash: List<Doc> = emptyList(),
    val types: List<String> = emptyList(),
    val fields: List<String> = emptyList(),
    val relations: List<Relation> = emptyList(),
)

val DEFAULT_TYPES = listOf(
    "Bản án", "Cáo trạng", "Nghị quyết", "Quyết định", "Chỉ thị", "Quy chế", "Quy định", "Thông cáo",
    "Thông báo", "Hướng dẫn", "Chương trình", "Kế hoạch", "Phương án", "Đề án", "Dự án", "Báo cáo",
    "Biên bản", "Tờ trình", "Hợp đồng", "Công văn", "Công điện", "Bản ghi nhớ", "Bản thỏa thuận",
    "Giấy ủy quyền", "Giấy mời", "Giấy giới thiệu", "Phiếu gửi", "Phiếu chuyển", "Lệnh", "Yêu cầu",
)
val DEFAULT_FIELDS = listOf("Hình sự", "Dân sự", "Hành chính", "Đảng - Đoàn thể", "Chuyên môn nghiệp vụ")

val REL_TYPES = listOf(
    "amendment" to "Sửa đổi / bổ sung",
    "replaces" to "Thay thế",
    "guides" to "Hướng dẫn",
    "basis" to "Căn cứ",
    "related" to "Liên quan",
)

fun relLabel(t: String): String = REL_TYPES.firstOrNull { it.first == t }?.second ?: "Liên quan"

fun Data.syncCategories(): Data {
    val t = (if (types.isEmpty()) DEFAULT_TYPES else types).toMutableList()
    val f = (if (fields.isEmpty()) DEFAULT_FIELDS else fields).toMutableList()
    for (d in docs) {
        if (d.type.isNotEmpty() && d.type !in t) t.add(d.type)
        if (d.field.isNotEmpty() && d.field !in f) f.add(d.field)
    }
    return copy(types = t, fields = f)
}

fun Data.issuers(): List<String> =
    docs.map { it.issuer }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }

fun Data.years(): List<String> =
    docs.filter { it.date.length >= 4 }.map { it.date.substring(0, 4) }.distinct().sortedDescending()

fun nowIso(): String = Instant.now().toString()

fun todayStamp(): String = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)

private val rng = SecureRandom()

fun newId(prefix: String): String =
    "${prefix}_${System.currentTimeMillis()}_${java.lang.Integer.toHexString(rng.nextInt()).padStart(8, '0')}"

// ---- ngày dd/MM/yyyy <-> ISO ----

private val VN_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

fun isoToVn(iso: String): String {
    if (iso.isEmpty()) return ""
    return try {
        LocalDate.parse(iso).format(VN_DATE_FMT)
    } catch (e: Exception) {
        ""
    }
}

fun formatDate(iso: String): String {
    if (iso.isEmpty()) return "---"
    return isoToVn(iso).ifEmpty { "---" }
}

/** "" nếu rỗng, ISO nếu hợp lệ, null nếu sai định dạng / ngày không tồn tại. */
fun vnToIso(s: String): String? {
    val t = s.trim()
    if (t.isEmpty()) return ""
    val p = t.split("/")
    if (p.size != 3 || p[2].length != 4) return null
    val d = p[0].toIntOrNull() ?: return null
    val m = p[1].toIntOrNull() ?: return null
    val y = p[2].toIntOrNull() ?: return null
    return try {
        LocalDate.of(y, m, d).toString()
    } catch (e: Exception) {
        null
    }
}

/** Tự chèn dấu "/" khi gõ ngày. */
fun maskDate(s: String): String {
    val d = s.filter { it.isDigit() }.take(8)
    return when {
        d.length > 4 -> "${d.substring(0, 2)}/${d.substring(2, 4)}/${d.substring(4)}"
        d.length > 2 -> "${d.substring(0, 2)}/${d.substring(2)}"
        else -> d
    }
}

/** Chuẩn hóa tiếng Việt không dấu, chữ thường để tìm kiếm linh hoạt. */
fun foldVi(s: String): String {
    if (s.isEmpty()) return ""
    val nfd = Normalizer.normalize(s, Normalizer.Form.NFD)
    val sb = StringBuilder(nfd.length)
    for (c in nfd) {
        when {
            Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> {}
            c == 'đ' || c == 'Đ' -> sb.append('d')
            else -> sb.append(c.lowercaseChar())
        }
    }
    return sb.toString()
}

fun haystack(d: Doc): String =
    foldVi(listOf(d.title, d.code, d.issuer, d.signer, d.position, d.note).filter { it.isNotEmpty() }.joinToString(" "))

fun guessMime(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "doc" -> "application/msword"
        "txt" -> "text/plain"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        else -> "application/octet-stream"
    }
}

/** Tên file chuẩn hóa khi mở/lưu: "Quyết định 15.2009.QĐ-TTg_21.01.2009.pdf" */
fun makeDownloadName(doc: Doc): String {
    val bad = "<>:\"\\|?*"
    val typ = doc.type.trim().ifEmpty { "Văn bản" }
    val codeRaw = doc.code.trim().ifEmpty { doc.id.ifEmpty { "khong-so" } }
    val code = codeRaw.replace('/', '.').filter { it !in bad }
    val date = isoToVn(doc.date).replace('/', '.')
    var base = "$typ $code".trim()
    if (date.isNotEmpty()) base += "_$date"
    base = base.filter { it !in bad }.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").trimEnd('.', ' ')
    val ext = doc.fileName?.substringAfterLast('.', "")?.lowercase()
        ?.takeIf { it.isNotEmpty() && it.length <= 10 && it.all { c -> c.isLetterOrDigit() } }
        ?: when (doc.fileType) {
            "application/pdf" -> "pdf"
            "text/plain" -> "txt"
            else -> "bin"
        }
    return "${base.ifEmpty { "VanBan" }}.$ext"
}
