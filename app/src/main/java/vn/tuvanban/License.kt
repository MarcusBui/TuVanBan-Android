package vn.tuvanban

import net.i2p.crypto.eddsa.EdDSAEngine
import net.i2p.crypto.eddsa.EdDSAPublicKey
import net.i2p.crypto.eddsa.spec.EdDSANamedCurveTable
import net.i2p.crypto.eddsa.spec.EdDSAPublicKeySpec
import java.security.MessageDigest
import java.time.LocalDate

/**
 * Kiểm tra khóa bản quyền – cùng định dạng với bản máy tính (Ed25519, 78 byte, Base32).
 * Khóa do chương trình keygen trên máy tính cấp; ứng dụng này chỉ chứa KHÓA CÔNG KHAI.
 *
 * Bố cục: [0]=phiên bản(1) [1..5)=ngày hết hạn (số ngày từ 1970-01-01, 0 = vĩnh viễn)
 *         [5..10)=mã máy (0 = mọi máy) [10..14)=serial  | 64 byte chữ ký
 */
object License {
    const val PREFIX = "TVB1"

    // !!! THAY bằng nội dung file keys/public.key của BẠN (64 ký tự hex) rồi build lại.
    const val PUBLIC_KEY_HEX = "434e20b0ede549a7735a32ef3752336f615562631792b54f8b6fed6bf85f36bd"

    private const val PAYLOAD_LEN = 14
    private const val SIG_LEN = 64
    private const val ALPHA = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    class Info(val expiryDay: Long, val serial: Long)

    sealed class Result {
        class Ok(val info: Info) : Result()
        class Fail(val message: String) : Result()
    }

    fun machineTag(uid: String): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("TVB-MACHINE|".toByteArray())
        md.update(uid.toByteArray())
        val t = md.digest().copyOf(5)
        if (t.all { it == 0.toByte() }) t[0] = 1
        return t
    }

    fun machineCode(tag: ByteArray): String {
        val h = tag.joinToString("") { "%02X".format(it) }
        return h.substring(0, 5) + "-" + h.substring(5)
    }

    fun today(): Long = LocalDate.now().toEpochDay()

    fun verify(key: String, myTag: ByteArray): Result {
        val compact = key.filter { it.isLetterOrDigit() }.uppercase()
        if (!compact.startsWith(PREFIX)) return Result.Fail("Khóa không đúng định dạng. Hãy kiểm tra lại (có thể thiếu hoặc thừa ký tự).")
        val raw = base32Decode(compact.substring(PREFIX.length))
            ?: return Result.Fail("Khóa không đúng định dạng. Hãy kiểm tra lại (có thể thiếu hoặc thừa ký tự).")
        if (raw.size != PAYLOAD_LEN + SIG_LEN || raw[0].toInt() != 1) {
            return Result.Fail("Khóa không đúng định dạng. Hãy kiểm tra lại (có thể thiếu hoặc thừa ký tự).")
        }
        val payload = raw.copyOfRange(0, PAYLOAD_LEN)
        val sig = raw.copyOfRange(PAYLOAD_LEN, raw.size)
        if (!verifySig(payload, sig)) return Result.Fail("Khóa không hợp lệ.")

        val expiry = u32(payload, 1)
        val tag = payload.copyOfRange(5, 10)
        val serial = u32(payload, 10)
        if (!tag.all { it == 0.toByte() } && !tag.contentEquals(myTag)) return Result.Fail("Khóa này được cấp cho máy khác.")
        if (expiry != 0L && today() > expiry) {
            return Result.Fail("Khóa đã hết hạn từ ngày ${isoToVn(LocalDate.ofEpochDay(expiry).toString())}.")
        }
        return Result.Ok(Info(expiry, serial))
    }

    fun expiryText(info: Info): String =
        if (info.expiryDay == 0L) "Vĩnh viễn" else isoToVn(LocalDate.ofEpochDay(info.expiryDay).toString())

    private fun u32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    private fun verifySig(payload: ByteArray, sig: ByteArray): Boolean = try {
        val spec = EdDSANamedCurveTable.getByName(EdDSANamedCurveTable.ED_25519)
        val pub = EdDSAPublicKey(EdDSAPublicKeySpec(hexDecode(PUBLIC_KEY_HEX), spec))
        val engine = EdDSAEngine(MessageDigest.getInstance(spec.hashAlgorithm))
        engine.initVerify(pub)
        engine.update(payload)
        engine.verify(sig)
    } catch (e: Exception) {
        false
    }

    private fun hexDecode(s: String): ByteArray =
        ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private fun base32Decode(s: String): ByteArray? {
        val out = ArrayList<Byte>()
        var buf = 0
        var bits = 0
        for (c in s) {
            val v = ALPHA.indexOf(c)
            if (v < 0) return null
            buf = (buf shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.add(((buf shr (bits - 8)) and 0xFF).toByte())
                bits -= 8
                buf = buf and ((1 shl bits) - 1)
            }
        }
        return out.toByteArray()
    }
}
