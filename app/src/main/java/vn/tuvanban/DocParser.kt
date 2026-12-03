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

/** Bộ quy tắc cho văn bản hành chính Việt Nam (Nghị định 30/2020) – cùng logic với bản máy tính.
 *  Đã port thêm logic parse của QLVB Pro (documentScanner.ts): ngày chỉ lấy ở đầu trang,
 *  khớp mờ cơ quan với danh mục đã biết, chuẩn hóa chữ hoa. */
object DocParser {
    private val IC = RegexOption.IGNORE_CASE
    private val NATIONAL = Regex("(?iu)c[ộo]ng\\s+h[òo]a\\s+x[ãa]\\s+h[ộo]i\\s+ch[ủu]\\s+ngh[ĩi]a\\s+vi[ệe]t\\s+nam")
    private val MOTTO = Regex("(?iu)[đd][ộo]c\\s+l[ậa]p\\s*[-–—]\\s*t[ựu]\\s+do\\s*[-–—]\\s*h[ạa]nh\\s+ph[úu]c")
    private val NUM = Regex("(?iu)(?<![\\p{L}\\d])(?:S[ốo]|5[ốo])\\s*[:.]?\\s*(\\d[\\p{L}\\d\\-/.]*(?:\\s*/\\s*[\\p{L}\\d\\-]+)*)")
    private val NUM_ALONE = Regex("(?iu)^(?:S|5)[ốo]\\s*[:.]?\\s*$")
    private val NUM_TOKEN = Regex("^(\\d[\\p{L}\\d\\-/.]*(?:\\s*/\\s*[\\p{L}\\d\\-]+)*)")
    private val NUM_START = Regex("(?iu)^(?:S|5)[ốo]")
    /** Nguyên âm "a" với mọi dấu thanh — OCR hay đọc sai dấu ("tháng" thành
     *  "thảng", "năm" thành "nam") nên ngày phải chấp nhận mọi biến thể
     *  (vd NQ 04/2025/NQ-HĐTP: "ngày 30 thảng 9 năm 2025"). */
    private const val A_TONES = "aàáảãạăằắẳẵặâầấẩẫậ"
    private val DATE1 = Regex("(?iu)ng[$A_TONES]y\\s*(\\d{1,2})\\s*th[$A_TONES]ng\\s*(\\d{1,2})\\s*n[$A_TONES]m\\s*(\\d{4})")
    private val DATE2 = Regex("(?iu)ng[$A_TONES]y\\s*(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{4})")
    private val NAME = Regex("^\\p{L}[\\p{L}\\p{M}]+(?: \\p{L}[\\p{L}\\p{M}]+){1,4}\$")
    private val SPACES = Regex("\\s+")
    private val SLASH = Regex("\\s*/\\s*")
    private val VV = Regex("(?iu)^\\(?\\s*(v/v|về việc)(?![\\p{L}])")
    private val VV_PREFIX = Regex("(?iu)^v/v\\s*[:.]?\\s*")
    private val VE = Regex("(?iu)^về")
    private val NUMBERED = Regex("^\\d+[.)]")
    private val MARKER = Regex("(?iu)^(TM|KT|TL|TUQ|Q)\\.\\s*")
    private val NOI_NHAN = Regex("(?iu)^n[ơo]i\\s+nh[ậa]n\\s*:?\\s*")
    private val AREA = Regex("^(TỈNH|THÀNH PHỐ|HUYỆN|QUẬN|XÃ|PHƯỜNG|THỊ XÃ|THỊ TRẤN)(?![\\p{L}])")

    /** Dòng mở đầu thân văn bản — ngày sau dòng này không còn là ngày ban hành (port QLVB). */
    private val BODY_START = Regex("(?iu)^(k[íi]nh\\s*g[ửu]i|c[ăa]n\\s*c[ứu]|th[ựư]c\\s*hi[ệe]n|theo\\s*đ[ềe]\\s*ngh[ịi]|đ[ểe]\\s*đ[ảa]m\\s*b[ảa]o|x[ée]t\\s*đ[ềe]\\s*ngh[ịi]|n[ơo]i\\s*nh[ậa]n|[I1]\\.\\s|[ĐD]i[ềe]u\\s*1\\b)")
    /** Dòng trích dẫn hoặc dấu giờ chụp ảnh — bỏ qua khi tìm ngày ban hành (port QLVB). */
    private val CITATION_OR_TIME = Regex("(?iu)c[ăa]n\\s*c[ứu]|th[ôo]ng\\s*t[ưư]\\s*s[ốô]|ngh[ịi]\\s*đ[ịi]nh\\s*s[ốô]|quy[ếe]t\\s*đ[ịi]nh\\s*s[ốô]|k[ếe]\\s*ho[ạa]ch\\s*s[ốô]|c[ôo]ng\\s*v[ăa]n\\s*s[ốô]|tr[ưư][ớo]c\\s*ng[aà]y|t[ừu]\\s*ng[aà]y|đ[ếe]n\\s*ng[aà]y|\\b\\d{1,2}:\\d{2}\\b)")
    private val KINK_GUI = Regex("(?iu)k[íi]nh\\s*g[ửu]i")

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

    /** Từ viết tắt được giữ nguyên khi hạ chữ hoa (port QLVB, gộp thêm từ viết tắt của app). */
    private val PRESERVED_ACRONYMS = setOf(
        "BCA", "UBND", "HĐND", "HDND", "CSCĐ", "CSCD", "K02", "CAT", "CAH", "CAP",
        "TW", "CP", "QH", "TTG", "BTL", "CAND", "VN", "CNXH", "XHCN", "TAND", "VKSND",
        "BHYT", "BHXH", "CBCS", "ANTT", "ATGT", "PCCC", "CNCH",
    )
    private val LOWER_KEEP = setOf(
        "của", "và", "về", "tại", "số",
        "khu", "vực", "đoàn", "lệnh", "sát", "cơ", "động", "nhân", "dân", "ban", "an",
    )
    private val AGENCY_KEYWORD_PATS = listOf(
        """bộ\s*tư\s*lệnh""",
        """bộ\s*công\s*an""",
        """trung\s*đoàn""",
        """tiểu\s*đoàn""",
        """cảnh\s*sát""",
        """cscđ|cscd""",
        """công\s*an""",
        """ủy\s*ban|uỷ\s*ban|ubnd""",
        """tỉnh\s*ủy|thành\s*ủy|đảng\s*ủy|huyện\s*ủy""",
        """cục\s+|phòng\s+|ban\s+|sở\s+|viện\s+|học\s*viện|trường\s+""",
        """chính\s*phủ|quốc\s*hội|bộ\s+[a-zà-ỹ]{2,}""",
        // "tòa án" với mọi biến thể dấu do OCR ("TÒA ẢN", "TOA AN") — vd
        // "TÒA ẢN NHẢN DẰN TÓI CAO" (NQ 04/2025/NQ-HĐTP).
        """t[òo][aà]\s*[aàáảãạ]n""",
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

    /** Bỏ dấu tiếng Việt + đ→d + thường, để so khớp không dấu (port `searchKey` của QLVB). */
    private fun foldVi(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            .replace('đ', 'd').replace('Đ', 'd')
            .lowercase()

    /** Mã đơn vị dạng 1–3 chữ + 2 số (vd E07, K02) — giữ nguyên khi hạ chữ hoa. */
    private fun isUnitCode(bare: String): Boolean {
        if (bare.length !in 3..5) return false
        if (!bare[bare.length - 2].isDigit() || !bare[bare.length - 1].isDigit()) return false
        return bare.dropLast(2).all { it.isLetter() }
    }

    /** Hạ tiêu đề IN HOA về Title Case, giữ nguyên từ viết tắt và mã đơn vị (port QLVB).
     *  Chỉ áp dụng khi hơn 75% chữ cái là chữ hoa. */
    private fun normalizeVnTitle(raw: String): String {
        val cleaned = raw.trim().split(SPACES).joinToString(" ")
        if (cleaned.isEmpty()) return ""
        val letters = cleaned.filter { it.isLetter() }
        val upper = letters.count { it.isUpperCase() }
        if (letters.length <= 4 || upper * 4 <= letters.length * 3) return cleaned
        return cleaned.split(" ").mapIndexed { idx, word ->
            val bare = word.filter { it.isLetterOrDigit() }.uppercase()
            when {
                bare == "CSCD" -> Regex("CSCD", IC).replaceFirst(word, "CSCĐ")
                bare in PRESERVED_ACRONYMS || isUnitCode(bare) -> word.uppercase()
                idx == 0 -> upperFirst(word.lowercase())
                else -> word.lowercase()
            }
        }.joinToString(" ")
    }

    /** Chuẩn hóa tên cơ quan (port QLVB): hạ chữ hoa, giữ từ viết tắt,
     *  sửa "CSCD" → "CSCĐ", giữ nguyên các từ nhỏ (của, và, về, tại, số...). */
    private fun normalizeAgencyName(raw: String): String {
        var cleaned = Regex("^[^A-Za-zÀ-ỹ]+").replaceFirst(raw, "")
        cleaned = Regex("[|_~*=`]+").replace(cleaned, " ")
        cleaned = cleaned.trim().split(SPACES).joinToString(" ")
        if (cleaned.isEmpty()) return ""
        var s = cleaned.split(" ").mapIndexed { idx, word ->
            val bare = word.filter { it.isLetterOrDigit() }.uppercase()
            when {
                bare == "CSCD" -> "CSCĐ"
                bare in PRESERVED_ACRONYMS || isUnitCode(bare) -> word.uppercase()
                idx == 0 -> upperFirst(word.lowercase())
                word.lowercase() in LOWER_KEEP -> word.lowercase()
                else -> upperFirst(word.lowercase())
            }
        }.joinToString(" ")
        for ((pat, rep) in listOf(
            "(?iu)\\bBộ Tư lệnh\\b" to "Bộ Tư lệnh",
            "(?iu)\\bBộ Công an\\b" to "Bộ Công an",
            "(?iu)\\bCảnh sát cơ động\\b" to "Cảnh sát cơ động",
            "(?iu)\\bTrung đoàn\\b" to "Trung đoàn",
            "(?iu)\\bTiểu đoàn\\b" to "Tiểu đoàn",
            "(?iu)\\bỦy ban nhân dân\\b" to "Ủy ban nhân dân",
        )) {
            s = Regex(pat).replace(s, rep)
        }
        return s.replace("CSCD", "CSCĐ")
    }

    /** Dòng có thể là tên cơ quan (port QLVB). */
    private fun isCleanAgencyLine(line: String): Boolean {
        val trimmed = Regex("^[^A-Za-zÀ-ỹ]+").replaceFirst(line, "").trim()
        if (trimmed.length < 5) return false
        if (Regex("""(?iu)^(s[ốôoổộ]|v\s*[/\\.,]\s*v|k[íi]nh\s*g[ửu]i|c[ộo]ng\s*h[òo]a|[đd][ộo]c\s*l[ậa]p)""").containsMatchIn(trimmed)) return false
        val letters = trimmed.count { it.isLetter() }
        val nonSpace = trimmed.count { !it.isWhitespace() }
        if (letters < 4 || letters.toFloat() / maxOf(1, nonSpace) < 0.65f) return false
        return true
    }

    /** Dòng khớp từ khóa cơ quan (port QLVB). */
    private fun agencyKeywordHit(l: String): Boolean =
        AGENCY_KEYWORD_PATS.any { Regex("(?iu)" + it).containsMatchIn(l) }

    /** Sửa lỗi số do OCR chữ nghiêng trong dòng ngày (port QLVB):
     *  "ngàyl7" → "ngày 17", "tháng ll" → "tháng 11", "tháng 1l" → "tháng 11". */
    private fun fixItalicDateLine(line: String): String {
        var s = line
        s = Regex("(?iu)([a-zà-ỹ])([lI|])(\\d)").replace(s, "$1 1$3")
        s = Regex("(\\d)([lI|])(\\s|$)").replace(s, "\${1}1$3")
        s = Regex("([lI|])(\\d)").replace(s, "1$2")
        s = Regex("\\b[lI|]{2}\\b").replace(s, "11")
        s = Regex("(?iu)(th[aàáảãạăằắẳẵặâầấẩẫậoô]{1,3}n?g?)\\s*([lI|])(\\s|$)").replace(s, "$1 1$3")
        s = Regex("(?iu)(ng[aàáảãạăằắẳẵặâầấẩẫậeêoôơuưyý]{1,4}y?)(\\d)").replace(s, "$1 $2")
        return s
    }

    /** Vị trí trong dòng gốc `l` mà tiền tố loại (dạng gập `typeFold`: không
     *  dấu, không khoảng trắng) kết thúc — so khớp bỏ qua khoảng trắng và
     *  dấu câu chen giữa ("QUYẾT, ĐỊNH" vẫn khớp "Quyết định"). Trả -1 nếu
     *  không khớp. Dựa trên việc foldVi() giữ nguyên độ dài chuỗi với chữ
     *  Việt (mỗi ký tự có dấu gập về đúng 1 ký tự gốc) nên chỉ số trên chuỗi
     *  đã gập khớp với chuỗi gốc. */
    private fun foldedPrefixEnd(l: String, typeFold: String): Int {
        val lf = foldVi(l)
        var j = 0
        for (i in lf.indices) {
            if (j >= typeFold.length) return i
            val c = lf[i]
            if (!c.isLetterOrDigit()) continue
            if (c != typeFold[j]) return -1
            j++
        }
        return if (j >= typeFold.length) l.length else -1
    }

    /** Tìm ngày trong các dòng cho trước. Bỏ qua dòng trích dẫn và dòng có dấu giờ;
     *  khi quét toàn văn thì dừng ở dòng mở đầu thân văn bản (port QLVB). */
    private fun findDateIn(lines: List<String>, headerOnly: Boolean): String? {
        for (raw in lines) {
            if (!headerOnly && BODY_START.containsMatchIn(raw)) break
            if (CITATION_OR_TIME.containsMatchIn(raw)) continue
            val l = fixItalicDateLine(raw)
            val m1 = DATE1.find(l)
            if (m1 != null) {
                val iso = vnToIso("${m1.groupValues[1]}/${m1.groupValues[2]}/${m1.groupValues[3]}")
                if (!iso.isNullOrEmpty()) return iso
            }
            val m2 = DATE2.find(l)
            if (m2 != null) {
                val iso = vnToIso("${m2.groupValues[1]}/${m2.groupValues[2]}/${m2.groupValues[3]}")
                if (!iso.isNullOrEmpty()) return iso
            }
        }
        return null
    }

    /** Khoảng cách Levenshtein theo ký tự (port QLVB). */
    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }

    /** Độ tương tự 0.0–1.0 giữa tên cơ quan OCR và 1 mục trong danh mục (port QLVB):
     *  chứa chuỗi ×0.95, Dice token (khớp mờ từng từ) ×0.65 + Levenshtein ký tự ×0.35. */
    private fun agencySimilarity(raw: String, candidate: String): Float {
        fun clean(s: String) = foldVi(s)
            .map { if (it.isLetterOrDigit() || it.isWhitespace()) it else ' ' }
            .joinToString("").trim().split(SPACES).joinToString(" ")
        val k1 = clean(raw)
        val k2 = clean(candidate)
        if (k1.isEmpty() || k2.isEmpty()) return 0f
        if (k1 == k2) return 1f
        val n1 = k1.length.toFloat()
        val n2 = k2.length.toFloat()
        val contains = if (k1.contains(k2) || k2.contains(k1)) minOf(n1, n2) / maxOf(n1, n2) else 0f
        val t1 = k1.split(" ")
        val t2 = k2.split(" ")
        var matched = 0
        for (w1 in t1) {
            if (t2.any { w2 -> w1 == w2 || (w1.length >= 4 && w2.length >= 4 && levenshtein(w1, w2) <= 1) }) matched++
        }
        val dice = (2 * matched).toFloat() / maxOf(1, t1.size + t2.size)
        val charScore = 1f - levenshtein(k1, k2).toFloat() / maxOf(n1, n2)
        return maxOf(contains * 0.95f, dice * 0.65f + charScore * 0.35f)
    }

    private fun digitGroups(s: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (c in s) {
            if (c.isDigit()) cur.append(c)
            else if (cur.isNotEmpty()) {
                out.add(cur.toString())
                cur.clear()
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    /** Khớp tên cơ quan OCR với danh mục đã biết, sửa lỗi chính tả OCR (port QLVB).
     *  Trả về (tên đã chốt, độ tương tự tốt nhất): khớp đúng → 1.0,
     *  snap mờ (>= 0.72) → độ tương tự đó, không khớp → 0.0.
     *  Khác QLVB: không snap khi số hiệu đơn vị khác nhau (số 7 vs số 8 là 2 đơn vị khác nhau). */
    private fun resolveIssuer(raw: String, known: List<String>): Pair<String, Float> {
        val cleaned = normalizeAgencyName(raw)
        if (known.isEmpty()) return cleaned to 0f
        known.firstOrNull { it.lowercase() == cleaned.lowercase() }?.let { return it to 1f }
        val rawDigits = digitGroups(cleaned)
        var best: Pair<String, Float>? = null
        for (cand in known) {
            if (rawDigits.isNotEmpty()) {
                val candDigits = digitGroups(cand)
                if (candDigits.isNotEmpty() && candDigits != rawDigits) continue
            }
            val sim = agencySimilarity(cleaned, cand)
            if (best == null || sim > best.second) best = cand to sim
        }
        val (cand, sim) = best ?: return cleaned to 0f
        return if (sim >= 0.72f) cand to sim else cleaned to 0f
    }

    private fun stripMarker(l: String) = MARKER.replaceFirst(l.trim(), "").trim()

    private fun collect(lines: List<String>, start: Int, maxn: Int): String {
        val acc = mutableListOf<String>()
        for (l in lines.drop(start).take(maxn)) {
            val ll = l.lowercase()
            val stop = STOP.any { ll.startsWith(it) }
            if (acc.isEmpty()) {
                // Dòng đầu sau tiêu đề loại thường là trích yếu IN HOA (OCR) —
                // vẫn lấy, chuẩn hóa chữ hoa ở bước sau (port QLVB).
                if (stop) break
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
        // Lượt 1 chỉ xét dòng BẮT ĐẦU bằng "Số" — tránh lấy nhầm số của văn bản
        // khác nhắc giữa dòng (vd "Kế hoạch số 45/... ngày ..."). Lượt 2 mới xét
        // mọi dòng còn lại. Bỏ qua câu viện dẫn ("Căn cứ ... số ...").
        // "Số:" đứng một mình cuối dòng thì số nằm ở dòng kế tiếp.
        var numIdx: Int? = null
        fun tryLine(i: Int): Int? {
            val l = lines[i]
            val ll = l.lowercase()
            if (ll.startsWith("căn cứ") || ll.startsWith("theo ")) return null
            val m = NUM.find(l)
            if (m != null) {
                val c = SLASH.replace(m.groupValues[1], "/").trim('.', ',', ';')
                if (c.isNotEmpty()) {
                    code = c
                    return i
                }
            }
            if (NUM_ALONE.matches(l.trim())) {
                val next = lines.getOrNull(i + 1)
                if (next != null) {
                    val c2 = NUM_TOKEN.find(next.trim())
                    if (c2 != null) {
                        val c = SLASH.replace(c2.groupValues[1], "/").trim('.', ',', ';')
                        if (c.isNotEmpty()) {
                            code = c
                            return i + 1
                        }
                    }
                }
            }
            return null
        }
        val n30 = minOf(lines.size, 30)
        for (i in 0 until n30) {
            if (NUM_START.containsMatchIn(lines[i].trim())) {
                val idx = tryLine(i)
                if (idx != null) {
                    numIdx = idx
                    break
                }
            }
        }
        if (numIdx == null) {
            for (i in 0 until n30) {
                val idx = tryLine(i)
                if (idx != null) {
                    numIdx = idx
                    break
                }
            }
        }

        // ---- ngày ban hành ----
        // Ưu tiên ngày trên dòng số, sau đó là 15 dòng đầu (bỏ qua dòng trích dẫn
        // và dòng có dấu giờ), cuối cùng mới quét toàn văn và dừng ở dòng mở đầu
        // thân văn bản (port QLVB).
        val header = lines.take(15)
        date = numIdx?.let { lines.getOrNull(it)?.let { l -> findDateIn(listOf(l), true) } }
            ?: findDateIn(header, true)
            ?: findDateIn(lines, false)

        // ---- loại văn bản ----
        // So khớp bỏ dấu + bỏ khoảng trắng: OCR hay chèn khoảng trắng trong từ
        // ("NGHỊ Q UYÉT") và đọc sai dấu ("QUYÉT" thay vì "QUYẾT") nên so khớp
        // nguyên chuỗi trượt — gập tên loại về dạng không dấu, không khoảng
        // trắng rồi mới so thì thấy dòng loại (vd NQ 04/2025/NQ-HĐTP). Các loại
        // trong danh mục gập ra đều khác nhau ("nghiquyet" ≠ "quyetdinh") nên
        // không khớp nhầm loại khác.
        val upsFlat = knownTypes.map { foldVi(it.uppercase()).replace(" ", "") to it }
        var typeIdx: Int? = null
        var typeRemainder: String? = null
        for ((i, l) in lines.take(45).withIndex()) {
            val k = l.filter { it.isLetterOrDigit() || it.isWhitespace() }.trim().uppercase()
            val kFlat = foldVi(k).replace(" ", "")
            val hit = upsFlat.firstOrNull { it.first == kFlat }
            if (hit != null) {
                docType = hit.second
                typeIdx = i
                break
            }
            // Tiêu đề loại + trích yếu gộp một dòng (vd "QUYẾT ĐỊNH Về việc...") —
            // khớp tiền tố khi dòng < 85 ký tự (port QLVB).
            val prefixHit = upsFlat.firstOrNull { kFlat.startsWith(it.first) && l.length < 85 }
            if (prefixHit != null) {
                docType = prefixHit.second
                typeIdx = i
                val end = foldedPrefixEnd(l, prefixHit.first)
                typeRemainder = if (end >= 0) l.drop(end).trim().trimStart(':', '.', ' ') else null
                break
            }
        }
        // `code` là var bị closure tryLine() giữ nên Kotlin không smart-cast
        // được sau khi kiểm tra null — copy sang val trước.
        val codeNow = code
        if (docType == null && codeNow != null) {
            for (part in codeNow.split('/').drop(1).reversed()) {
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
        if (typeIdx != null) {
            // Trích yếu nằm ngay trên dòng loại — không gom thêm dòng sau
            // (dòng sau thường là khối ký "TM. ỦY BAN NHÂN DÂN").
            about = typeRemainder ?: collect(lines, typeIdx + 1, 4)
        }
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
        // Không có tiêu đề loại nhưng có "Kính gửi:" trong văn bản → Công văn (port QLVB).
        if (docType == null && typeIdx == null && KINK_GUI.containsMatchIn(text)) {
            docType = "Công văn"
        }
        if (about.isNotEmpty()) {
            var a = about.trim().trim('(', ')').trim()
            a = VV_PREFIX.replaceFirst(a, "về việc ")
            a = a.trimEnd('.', ':', ';', ',', ' ')
            a = normalizeVnTitle(a)
            val ve = VE.containsMatchIn(a)
            val typed = typeIdx != null || vv
            val dt = docType
            title = if (dt != null && (ve || typed)) "$dt ${firstLower(a)}" else upperFirst(a)
        }

        // ---- cơ quan ban hành ----
        // Chỉ xét các dòng TRÊN dòng "Số:" (port QLVB): ưu tiên dòng khớp từ khóa
        // cơ quan (Bộ/Cục/Phòng/Sở/UBND/Trung đoàn/CSCĐ...), lấy dòng khớp cuối cùng
        // (thường là dòng dưới in đậm trong tiêu đề 2 dòng); nếu không có thì lấy
        // dòng sạch cuối cùng. Dòng không cần toàn chữ hoa — OCR hay trả lẫn lộn.
        val limit = numIdx ?: minOf(lines.size, 8)
        val cands = mutableListOf<String>()
        for (l in lines.take(limit)) {
            var a = NATIONAL.replace(l, "")
            a = MOTTO.replace(a, "")
            a = a.trim { it in " -–—*_." }
            if (a.isEmpty() || !isCleanAgencyLine(a)) continue
            val up = a.uppercase()
            if (listOf("CỘNG HÒA", "CỘNG HOÀ", "VIỆT NAM", "ĐỘC LẬP", "TỰ DO", "HẠNH PHÚC").any { up.contains(it) }) continue
            cands.add(a)
        }
        val chosenIdx = cands.indexOfLast { agencyKeywordHit(it) }.takeIf { it >= 0 }
            ?: cands.lastIndex.takeIf { it >= 0 }
        if (chosenIdx != null) {
            var raw = cands[chosenIdx]
            if (chosenIdx > 0 && AREA.containsMatchIn(raw)) {
                // Dòng cuối chỉ là địa danh (vd "TỈNH CÀ MAU") thì ghép với dòng trên.
                raw = cands[chosenIdx - 1] + " " + raw
            }
            // Khớp mờ với danh mục đã biết để sửa lỗi chính tả OCR
            // (vd "Trung Doan CSCD so 7" → "Trung đoàn CSCĐ số 7").
            val (iss, _) = resolveIssuer(raw, knownIssuers)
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
