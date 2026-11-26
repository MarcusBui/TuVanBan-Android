package vn.tuvanban

import java.text.Normalizer

/** Kết quả tách thông tin từ nội dung văn bản (chỉ là gợi ý, người dùng luôn kiểm tra lại). */
data class Parsed(
    val code: String? = null,
    val title: String? = null,
    val docType: String? = null,
    val issuer: String? = null,
    val signer: String? = null,
    val position: String? = null,
    val date: String? = null, // ISO yyyy-MM-dd
)

/** Bộ quy tắc cho văn bản hành chính Việt Nam (Nghị định 30/2020) – cùng logic với bản máy tính. */
object DocParser {
    private val IC = RegexOption.IGNORE_CASE
    private val NATIONAL = Regex("c[ộo]ng\\s+h[òo]a\\s+x[ãa]\\s+h[ộo]i\\s+ch[ủu]\\s+ngh[ĩi]a\\s+vi[ệe]t\\s+nam", IC)
    private val MOTTO = Regex("[đd][ộo]c\\s+l[ậa]p\\s*[-–—]\\s*t[ựu]\\s+do\\s*[-–—]\\s*h[ạa]nh\\s+ph[úu]c", IC)
    private val NUM = Regex("(?<![\\p{L}\\d])S[ốo]\\s*[:.]?\\s*(\\d[\\p{L}\\d\\-/.]*(?:\\s*/\\s*[\\p{L}\\d\\-]+)*)", IC)
    private val DATE1 = Regex("ng[àa]y\\s+(\\d{1,2})\\s+th[áa]ng\\s+(\\d{1,2})\\s+n[ăa]m\\s+(\\d{4})", IC)
    private val DATE2 = Regex("ng[àa]y\\s+(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{4})", IC)
    private val NAME = Regex("^\\p{L}[\\p{L}\\p{M}]+(?: \\p{L}[\\p{L}\\p{M}]+){1,4}\$")
    private val SPACES = Regex("\\s+")
    private val SLASH = Regex("\\s*/\\s*")
    private val VV = Regex("^\\(?\\s*(v/v|về việc)(?![\\p{L}])", IC)
    private val VV_PREFIX = Regex("^v/v\\s*[:.]?\\s*", IC)
    private val VE = Regex("^về", IC)
    private val NUMBERED = Regex("^\\d+[.)]")
    private val MARKER = Regex("^(TM|KT|TL|TUQ|Q)\\.\\s*", IC)
    private val NOI_NHAN = Regex("^n[ơo]i\\s+nh[ậa]n\\s*:?\\s*", IC)
    private val AREA = Regex("^(TỈNH|THÀNH PHỐ|HUYỆN|QUẬN|XÃ|PHƯỜNG|THỊ XÃ|THỊ TRẤN)(?![\\p{L}])")

    private val STOP = listOf("căn cứ", "theo ", "kính gửi", "điều ", "xét ", "thực hiện", "nơi nhận")
    private val ROLES = listOf(
        "TỔNG GIÁM ĐỐC", "PHÓ GIÁM ĐỐC", "GIÁM ĐỐC", "PHÓ THỦ TƯỚNG", "THỦ TƯỚNG", "PHÓ CHỦ TỊCH", "CHỦ TỊCH",
        "THỨ TRƯỞNG", "BỘ TRƯỞNG", "TỔNG CỤC TRƯỞNG", "CỤC TRƯỞNG", "PHÓ CHÁNH ÁN", "CHÁNH ÁN", "PHÓ VIỆN TRƯỞNG",
        "VIỆN TRƯỞNG", "HIỆU TRƯỞNG", "PHÓ TRƯỞNG PHÒNG", "TRƯỞNG PHÒNG", "PHÓ BÍ THƯ", "BÍ THƯ", "TRƯỞNG BAN",
        "PHÓ TRƯỞNG BAN", "CHÁNH VĂN PHÒNG", "CHỈ HUY TRƯỞNG", "CHỈ HUY", "CHÁNH THANH TRA", "TRƯỞNG CÔNG AN",
        "THẨM PHÁN", "KIỂM SÁT VIÊN",
    )
    private val ACRONYMS = setOf(
        "UBND", "HĐND", "TAND", "VKSND", "MTTQ", "BCH", "TNHH", "CP", "TW", "ĐCSVN", "CSGT", "PCCC", "BHXH", "BHYT", "LĐTBXH", "TP", "TX", "TT",
    )
    private val CODE_TYPES = mapOf(
        "QĐ" to "Quyết định", "NQ" to "Nghị quyết", "CT" to "Chỉ thị", "TB" to "Thông báo", "KH" to "Kế hoạch",
        "BC" to "Báo cáo", "TTR" to "Tờ trình", "HD" to "Hướng dẫn", "QC" to "Quy chế", "BB" to "Biên bản",
        "HĐ" to "Hợp đồng", "GM" to "Giấy mời", "CTR" to "Chương trình", "PA" to "Phương án", "ĐA" to "Đề án",
        "DA" to "Dự án", "CV" to "Công văn", "CĐ" to "Công điện",
    )

    private fun isUpper(s: String): Boolean {
        val al = s.filter { it.isLetter() }
        return al.length >= 2 && al.all { it.isUpperCase() }
    }

    private fun upperFirst(s: String) = s.replaceFirstChar { it.uppercaseChar() }

    /** Hạ chữ cái đầu, trừ khi từ đầu là từ viết tắt (UBND...). */
    private fun firstLower(s: String): String {
        if (s.isEmpty()) return s
        val second = s.getOrNull(1)
        return if (s[0].isUpperCase() && (second == null || !second.isUpperCase())) s[0].lowercaseChar() + s.substring(1) else s
    }

    private fun sentenceCase(s: String) = upperFirst(s.trim().lowercase())

    private fun noVowel(w: String): Boolean {
        val base = Normalizer.normalize(w, Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            .uppercase()
        return base.none { it in "AEIOUY" }
    }

    private fun titleCase(s: String): String =
        s.split(SPACES).filter { it.isNotEmpty() }.joinToString(" ") { w ->
            val up = w.uppercase()
            if (up in ACRONYMS || (w.length >= 2 && noVowel(w))) up else upperFirst(w.lowercase())
        }

    private fun stripMarker(l: String) = MARKER.replaceFirst(l.trim(), "").trim()

    private fun collect(lines: List<String>, start: Int, maxn: Int): String {
        val acc = mutableListOf<String>()
        for (l in lines.drop(start).take(maxn)) {
            val ll = l.lowercase()
            val stop = STOP.any { ll.startsWith(it) }
            if (acc.isEmpty()) {
                if (stop || isUpper(l)) break
            } else if (stop || isUpper(l) || NUMBERED.containsMatchIn(l)) {
                break
            }
            acc.add(l)
        }
        return acc.joinToString(" ")
    }

    fun parse(rawText: String, knownTypes: List<String>, knownIssuers: List<String>): Parsed {
        val text = Normalizer.normalize(rawText, Normalizer.Form.NFC)
        val lines = text.lines().map { it.trim().split(SPACES).joinToString(" ") }.filter { it.isNotEmpty() }

        var code: String? = null
        var date: String? = null
        var docType: String? = null
        var title: String? = null
        var issuer: String? = null
        var position: String? = null
        var signer: String? = null

        // ---- số / ký hiệu ----
        var numIdx: Int? = null
        for ((i, l) in lines.take(30).withIndex()) {
            val m = NUM.find(l) ?: continue
            val c = SLASH.replace(m.groupValues[1], "/").trim('.', ',', ';')
            if (c.isNotEmpty()) {
                code = c
                numIdx = i
                break
            }
        }

        // ---- ngày ban hành (lần xuất hiện đầu tiên) ----
        for (l in lines) {
            val m = DATE1.find(l) ?: DATE2.find(l) ?: continue
            val iso = vnToIso("${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}")
            if (!iso.isNullOrEmpty()) {
                date = iso
                break
            }
        }

        // ---- loại văn bản ----
        val ups = knownTypes.map { it.uppercase() to it }
        var typeIdx: Int? = null
        for ((i, l) in lines.take(45).withIndex()) {
            val k = l.filter { it.isLetterOrDigit() || it.isWhitespace() }.trim().uppercase()
            val hit = ups.firstOrNull { it.first == k }
            if (hit != null) {
                docType = hit.second
                typeIdx = i
                break
            }
        }
        if (docType == null && code != null) {
            for (part in code.split('/').drop(1).reversed()) {
                val t = CODE_TYPES[part.split('-').first().uppercase()]
                if (t != null) {
                    docType = t
                    break
                }
            }
        }

        // ---- trích yếu -> tiêu đề ----
        var about = ""
        var vv = false
        if (typeIdx != null) about = collect(lines, typeIdx + 1, 4)
        if (about.isEmpty()) {
            for ((i, l) in lines.take(40).withIndex()) {
                if (VV.containsMatchIn(l)) {
                    about = collect(lines, i, 3)
                    vv = true
                    break
                }
            }
        }
        if (vv && docType == null) docType = "Công văn"
        if (about.isNotEmpty()) {
            var a = about.trim().trim('(', ')').trim()
            a = VV_PREFIX.replaceFirst(a, "về việc ")
            a = a.trimEnd('.', ':', ';', ',', ' ')
            val ve = VE.containsMatchIn(a)
            val typed = typeIdx != null || vv
            val dt = docType
            title = if (dt != null && (ve || typed)) "$dt ${firstLower(a)}" else upperFirst(a)
        }

        // ---- cơ quan ban hành ----
        val limit = numIdx ?: minOf(lines.size, 8)
        val cands = mutableListOf<String>()
        for (l in lines.take(limit)) {
            var a = NATIONAL.replace(l, "")
            a = MOTTO.replace(a, "")
            a = a.trim { it in " -–—*_." }
            if (a.isEmpty() || !isUpper(a)) continue
            val up = a.uppercase()
            if (listOf("CỘNG HÒA", "CỘNG HOÀ", "VIỆT NAM", "ĐỘC LẬP", "TỰ DO", "HẠNH PHÚC").any { up.contains(it) }) continue
            cands.add(a)
        }
        if (cands.isNotEmpty()) {
            var last = cands.last()
            if (cands.size > 1 && AREA.containsMatchIn(last)) last = cands[cands.size - 2] + " " + last
            var iss = titleCase(last)
            knownIssuers.firstOrNull { it.lowercase() == iss.lowercase() }?.let { iss = it }
            issuer = iss
        }

        // ---- chức vụ & người ký ----
        val tail = lines.takeLast(30)
        fun rn(l: String) = stripMarker(NOI_NHAN.replaceFirst(l, ""))
        var roleIdx: Int? = null
        for (i in tail.indices.reversed()) {
            val t = rn(tail[i])
            val s = t.uppercase()
            if (t.isNotEmpty() && isUpper(t) && ROLES.any { s == it || s.startsWith("$it ") }) {
                roleIdx = i
                break
            }
        }
        if (roleIdx != null) {
            position = sentenceCase(rn(tail[roleIdx]))
            for (l in tail.drop(roleIdx + 1).take(9)) {
                if (l.startsWith("(") || l.startsWith("-") || l.startsWith("•") || l.contains(':') || l.contains(';')) continue
                val up = l.uppercase()
                val roleOrNn = isUpper(l) && (ROLES.any { up.startsWith(it) } || up.startsWith("NƠI NHẬN"))
                if (NAME.matches(l) && !roleOrNn) {
                    signer = if (isUpper(l)) titleCase(l) else l
                    break
                }
            }
        }
        return Parsed(code, title, docType, issuer, signer, position, date)
    }
}
