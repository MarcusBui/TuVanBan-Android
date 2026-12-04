package vn.tuvanban

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocParserTest {
    private val types = listOf("Bản án", "Nghị quyết", "Quyết định", "Chỉ thị", "Thông báo", "Công văn", "Kế hoạch", "Báo cáo")

    @Test
    fun quyetDinh() {
        val s = """
            THỦ TƯỚNG CHÍNH PHỦ
            Số: 15/2009/QĐ-TTg
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 21 tháng 01 năm 2009
            QUYẾT ĐỊNH
            Về việc hưởng chế độ phụ cấp đặc thù quân sự
            THỦ TƯỚNG CHÍNH PHỦ
            Căn cứ Luật Tổ chức Chính phủ ngày 25 tháng 12 năm 2001;
            Điều 1. Áp dụng.
            Nơi nhận:
            KT. THỦ TƯỚNG
            PHÓ THỦ TƯỚNG
            - Như Điều 3;
            - Lưu: VT.
            Nguyễn Sinh Hùng
        """.trimIndent()
        val p = DocParser.parse(s, types, listOf("Chính phủ"))
        assertEquals("15/2009/QĐ-TTg", p.code)
        assertEquals("2009-01-21", p.date)
        assertEquals("Quyết định", p.docType)
        assertEquals("Quyết định về việc hưởng chế độ phụ cấp đặc thù quân sự", p.title)
        assertEquals("Thủ Tướng Chính Phủ", p.issuer)
        assertEquals("Phó thủ tướng", p.position)
        assertEquals("Nguyễn Sinh Hùng", p.signer)
    }

    @Test
    fun congVan() {
        val s = """
            ỦY BAN NHÂN DÂN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            TỈNH ABC Độc lập - Tự do - Hạnh phúc
            SỞ Y TẾ
            Số: 123 /SYT-NVY Hà Nội, ngày 5 tháng 3 năm 2024
            V/v hướng dẫn công tác phòng chống dịch
            Kính gửi: Các bệnh viện
            Nơi nhận: GIÁM ĐỐC
            - Như trên;
            (Đã ký)
            TRẦN VĂN BÌNH
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("123/SYT-NVY", p.code)
        assertEquals("2024-03-05", p.date)
        assertEquals("Công văn", p.docType)
        assertEquals("Công văn về việc hướng dẫn công tác phòng chống dịch", p.title)
        assertEquals("Giám đốc", p.position)
        assertEquals("Trần Văn Bình", p.signer)
    }

    @Test
    fun baoCaoVietTat() {
        val s = """
            UBND HUYỆN X
            Số: 45/BC-UBND
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            X, ngày 1 tháng 12 năm 2023
            BÁO CÁO
            Kết quả thực hiện nhiệm vụ năm 2023
            và phương hướng năm 2024
            Căn cứ Kế hoạch số 1;
            TM. ỦY BAN NHÂN DÂN
            CHỦ TỊCH
            Lê Thị Cúc
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("UBND Huyện X", p.issuer)
        assertEquals("Báo cáo kết quả thực hiện nhiệm vụ năm 2023 và phương hướng năm 2024", p.title)
        assertEquals("Lê Thị Cúc", p.signer)
    }

    @Test
    fun ngayOcrChuNghieng() {
        // OCR chữ nghiêng đọc "1" thành "l": "ngàyl7", "tháng ll".
        val s = """
            ỦY BAN NHÂN DÂN TỈNH ABC
            Số: 123/QĐ-UBND
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngàyl7 tháng ll năm 2026
            QUYẾT ĐỊNH
            Về việc thành lập tổ công tác
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("2026-11-17", p.date)
    }

    @Test
    fun ngayDinhDangDinh() {
        // OCR dính chữ và số: "ngày17 tháng 11 năm 2026".
        val s = """
            ỦY BAN NHÂN DÂN TỈNH ABC
            Số: 123/QĐ-UBND
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày17 tháng 11 năm 2026
            QUYẾT ĐỊNH
            Về việc thành lập tổ công tác
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("2026-11-17", p.date)
    }

    @Test
    fun ngayBoTrichDanGiuaDong() {
        // Ngày trong câu viện dẫn nằm GIỮA dòng (không ở đầu dòng) phải bị
        // bỏ qua — ngày ban hành thật nằm ở dòng sau.
        val s = """
            ỦY BAN NHÂN DÂN TỈNH ABC
            Xét đề nghị của Giám đốc Sở Tài chính tại Công văn số 45/STC ngày 10 tháng 1 năm 2023;
            Số: 123/QĐ-UBND
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 5 tháng 3 năm 2024
            QUYẾT ĐỊNH
            Về việc thành lập tổ công tác
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("2024-03-05", p.date)
    }

    @Test
    fun coQuanKhopMo() {
        // OCR mất dấu + sai chính tả: "TRUNG DOAN CSCD SO 7" vẫn khớp về
        // đúng tên trong danh mục.
        val s = """
            TRUNG DOAN CSCD SO 7
            Số: 12/KH-E07
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 5 tháng 3 năm 2024
            KẾ HOẠCH
            Về việc huấn luyện
        """.trimIndent()
        val p = DocParser.parse(s, types, listOf("Trung đoàn CSCĐ số 7"))
        assertEquals("Trung đoàn CSCĐ số 7", p.issuer)
    }

    @Test
    fun tieuDeChuHoa() {
        // Trích yếu IN HOA toàn bộ (OCR) được hạ về Title Case.
        val s = """
            THỦ TƯỚNG CHÍNH PHỦ
            Số: 15/2009/QĐ-TTg
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 21 tháng 01 năm 2009
            QUYẾT ĐỊNH
            VỀ VIỆC HƯỞNG CHẾ ĐỘ PHỤ CẤP ĐẶC THÙ QUÂN SỰ
            THỦ TƯỚNG CHÍNH PHỦ
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("Quyết định về việc hưởng chế độ phụ cấp đặc thù quân sự", p.title)
    }

    @Test
    fun loaiTieuDeGhepDong() {
        // Tiêu đề loại + trích yếu gộp một dòng.
        val s = """
            ỦY BAN NHÂN DÂN TỈNH ABC
            Số: 123/QĐ-UBND
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 5 tháng 3 năm 2024
            QUYẾT ĐỊNH Về việc thành lập tổ công tác
            TM. ỦY BAN NHÂN DÂN
            CHỦ TỊCH
            Lê Thị Cúc
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("Quyết định", p.docType)
        assertEquals("Quyết định về việc thành lập tổ công tác", p.title)
    }

    @Test
    fun soNamOOcr() {
        // OCR đọc "S" thành "5": "5ố: 45/BC-UBND".
        val s = """
            SỞ Y TẾ
            5ố: 45/BC-UBND
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 5 tháng 3 năm 2024
            BÁO CÁO
            Kết quả thực hiện nhiệm vụ
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("45/BC-UBND", p.code)
    }

    @Test
    fun congVanKinhGuiKhongTieuDe() {
        // Không có tiêu đề loại nhưng có "Kính gửi:" → Công văn.
        val s = """
            SỞ Y TẾ
            Số: 123/SYT-NVY
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 5 tháng 3 năm 2024
            V/v hướng dẫn công tác phòng chống dịch
            Kính gửi: Các bệnh viện
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("Công văn", p.docType)
    }

    @Test
    fun coQuanKhongSnapKhacSoHieu() {
        // "số 8" vs "số 7" là 2 đơn vị khác nhau — không được snap nhầm.
        val s = """
            TRUNG ĐOÀN CSCĐ SỐ 8
            Số: 12/KH-E08
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 5 tháng 3 năm 2024
            KẾ HOẠCH
            Về việc huấn luyện
        """.trimIndent()
        val p = DocParser.parse(s, types, listOf("Trung đoàn CSCĐ số 7"))
        assertEquals("Trung đoàn CSCĐ số 8", p.issuer)
    }

    @Test
    fun nghiQuyet04_2025() {
        // Văn bản thật NQ 04/2025/NQ-HĐTP (text layer ABBYY, chữ OCR bẩn):
        // "thảng" thay vì "tháng", "NGHỊ Q UYÉT" (khoảng trắng + sai dấu
        // trong QUYẾT), "TÒA ẢN NHẢN DẰN TÓI CAO". Trước bản sửa: ngày mất
        // (form mặc định về hôm nay), tiêu đề sai thành "Nghị quyết này
        // hướng dẫn..." (khớp nhầm dòng trong thân văn bản).
        val s = """
            HỘI ĐÒNG THẨM PHÁN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            TÒA ẢN NHẢN DẰN TÓI CAO Độc lập - Tự do - Hạnh phúc
            Số: 04/2025/NQ-HĐTP Hà Nội, ngày 30 thảng 9 năm 2025
            NGHỊ Q UYÉT
            Huớng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng
            trách nhiêm hình sư quy đinh tai Điều 51 và Điều 52 của Bô luât Hình sư
            Căn cứ Luật Tổ chức Tòa án nhân dân số 34/2024/QH15 đã được sửa đổi,
            bẻ sung một sổ điều theo Luật số 81/2025/QH15;
            Hội đồng Thẩm phản Tòa ản nhân dân tối cao ban hành Nghị quyết hướng dẫn
            áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng trách
            nhiệm hình sự quy định tại Điểu 51 và Điều 52 của Bộ luật Hình sự.
            Điều 1. Phạm vi điều chỉnh
            Nghị quyết này hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự,
        """.trimIndent()
        val p = DocParser.parse(s, types, listOf("Tòa án nhân dân tối cao"))
        assertEquals("04/2025/NQ-HĐTP", p.code)
        assertEquals("2025-09-30", p.date)
        assertEquals("Nghị quyết", p.docType)
        // Tiêu đề hạ chữ đầu theo kiểu có sẵn (firstLower) nên "Huớng" thành
        // "huớng" — giống "Quyết định về việc...".
        assertTrue(p.title?.startsWith("Nghị quyết huớng dẫn áp dụng") == true)
        assertTrue(p.title?.contains("giảm nhẹ trách nhiệm hình sự") == true)
        assertEquals("Tòa án nhân dân tối cao", p.issuer)
    }

    @Test
    fun citationAndTimeLinesSkippedForDate() {
        // Hồi quy: CITATION_OR_TIME từng thừa 1 dấu ')' cuối mẫu nên
        // object DocParser không khởi tạo được (PatternSyntaxException →
        // ExceptionInInitializerError) và mọi lần nhận diện ở form đều gãy.
        // Dòng trích dẫn và dòng có dấu giờ chứa ngày khác phải bị bỏ qua
        // khi tìm ngày ban hành; ngày lấy phải là ngày trên dòng "Hà Nội, ...".
        val s = """
            HỘI ĐỒNG THẨM PHÁN
            TÒA ÁN NHÂN DÂN TỐI CAO
            Căn cứ Nghị định số 30/2020/NĐ-CP ngày 30 tháng 3 năm 2020;
            Ảnh chụp lúc 10:30 ngày 01 tháng 01 năm 2026
            Số: 04/2025/NQ-HĐTP
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 30 tháng 9 năm 2025
            NGHỊ QUYẾT
            Hướng dẫn áp dụng một số quy định của Bộ luật Tố tụng hình sự
            Điều 1. Phạm vi điều chỉnh
        """.trimIndent()
        val p = DocParser.parse(s, types, listOf("Tòa án nhân dân tối cao"))
        assertEquals("04/2025/NQ-HĐTP", p.code)
        assertEquals("2025-09-30", p.date)
    }
}
