package vn.tuvanban

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

/**
 * Tự cập nhật trong app — port logic QLHS Android (www/index.html:
 * checkAndroidUpdate / installAndroidUpdate + AndroidBridge trong
 * MainActivity.java) sang Kotlin native.
 *
 * Chỉ tải APK từ GitHub Releases của chính repo này (kiểm tra host +
 * đường dẫn), so semver với bản đang cài, tải bằng DownloadManager rồi
 * mở trình cài đặt hệ thống — cài đè tại chỗ, không cần gỡ bản cũ (sau
 * khi đã chuyển sang bản release một lần). Bản đang cài mà ký bằng khóa
 * khác với keystore release chung thì KHÔNG tải mà báo phải sao lưu rồi
 * gỡ ra cài lại bản release một lần.
 *
 * Cần có release GitHub thì nút cập nhật mới chạy được: tag vX.Y.Z
 * (vd v1.0.0) + asset APK (vd app-release.apk). Chưa có release thì nút
 * báo "Chưa có bản APK mới." / "Không kiểm tra được...".
 */
object AppUpdater {

    private const val UPDATE_API =
        "https://api.github.com/repos/MarcusBui/TuVanBan-Android/releases/latest"

    // Fingerprint SHA-256 keystore release CHUNG cho cả 3 app (Tủ văn bản,
    // QLHS, Keygen) — khớp hằng số RELEASE_KEY_FINGERPRINT bên QLHS.
    private const val RELEASE_KEY_FINGERPRINT =
        "43:83:9E:57:49:23:AB:FC:B0:63:3B:31:8F:7A:C4:1D:6F:FF:CE:13:0C:0B:BA:76:F6:DD:20:9B:52:8D:E8:17"

    private const val PREFS_NAME = "tvb_update"
    private const val KEY_DL_ID = "apk_download_id"
    private const val KEY_DL_FILE = "apk_download_file"
    private const val KEY_DL_VERSION = "apk_download_version"
    private const val KEY_DL_SIZE = "apk_download_size"

    data class UpdateInfo(
        val version: String = "",
        val currentVersion: String = "",
        val available: Boolean = false,
        val url: String = "",
        val size: Long = -1,
        val fileName: String = "",
        val error: String = "",
        val noApk: Boolean = false,
        val signatureMismatch: Boolean = false,
    )

    sealed interface DownloadFinish {
        /** Không phải lượt tải của updater — bỏ qua. */
        data object Ignored : DownloadFinish

        /** Đã xử lý xong lượt tải — hiện câu này lên trạng thái. */
        data class Done(val statusText: String) : DownloadFinish
    }

    // ====================================================================== semver (thuần, có test)

    /** "v1.2.3" / "1.2" -> [1, 2, 3]; null khi không phải semver. */
    fun parseSemver(v: String?): List<Int>? {
        if (v == null) return null
        var s = v.trim()
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1)
        s = s.split("-")[0].split("+")[0]
        if (s.isEmpty()) return null
        val parts = s.split(".")
        if (parts.isEmpty() || parts.size > 3) return null
        val nums = mutableListOf<Int>()
        for (i in 0 until 3) {
            val p = parts.getOrNull(i) ?: "0"
            if (p.isEmpty() || !p.all { it.isDigit() }) return null
            nums.add(p.toIntOrNull() ?: return null)
        }
        return nums
    }

    /** -1 = a cũ hơn b, 0 = bằng nhau, 1 = a mới hơn b. */
    fun compareSemver(a: String?, b: String?): Int {
        val pa = parseSemver(a) ?: return 0
        val pb = parseSemver(b) ?: return 0
        for (i in 0 until 3) {
            if (pa[i] != pb[i]) return if (pa[i] < pb[i]) -1 else 1
        }
        return 0
    }

    /** Chỉ chấp nhận link APK từ GitHub Releases của chính repo này. */
    fun isAllowedApkUrl(url: String?): Boolean {
        return try {
            val u = URL(url ?: "")
            if (u.protocol != "https") return false
            val host = u.host ?: ""
            if (host != "github.com" && host != "objects.githubusercontent.com") return false
            (u.path ?: "").contains("/MarcusBui/TuVanBan-Android/releases/download/")
        } catch (e: Exception) {
            false
        }
    }

    // ====================================================================== phiên bản + chữ ký

    /** Tên phiên bản đang cài (vd "1.0.0"), "" khi không đọc được. */
    fun appVersionName(context: Context): String {
        return try {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            pi.versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    @Suppress("DEPRECATION")
    private fun sha256Hex(data: ByteArray): String {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            md.digest(data).joinToString(":") { "%02X".format(it) }
        } catch (e: Exception) {
            ""
        }
    }

    /** SHA-256 (dạng AA:BB:...) của chứng chỉ ký app đang cài. */
    @Suppress("DEPRECATION")
    fun signingCertSha256(context: Context): String {
        return try {
            var fp = ""
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pi = context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
                val sigs = pi.signingInfo?.apkContentsSigners
                if (!sigs.isNullOrEmpty()) fp = sha256Hex(sigs[0].toByteArray())
            } else {
                val pi = context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES,
                )
                if (!pi.signatures.isNullOrEmpty()) fp = sha256Hex(pi.signatures[0].toByteArray())
            }
            fp
        } catch (e: Exception) {
            ""
        }
    }

    /** true = đúng keystore release, false = ký bằng khóa khác, null = không đọc được (không chặn). */
    fun isReleaseSignedBuild(context: Context): Boolean? {
        val fp = signingCertSha256(context).uppercase().replace(" ", "")
        if (fp.isEmpty()) return null
        return fp == RELEASE_KEY_FINGERPRINT
    }

    fun canInstallUnknownApps(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.packageManager.canRequestPackageInstalls()
            } else {
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    fun openUnknownAppSourcesSettings(context: Context) {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:" + context.packageName)
                }
            } else {
                Intent(Settings.ACTION_SECURITY_SETTINGS)
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:" + context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (ignored: Exception) {
            }
        }
    }

    // ====================================================================== kiểm tra bản mới

    /** Kiểm tra bản mới trên GitHub Releases (gọi từ coroutine, timeout 10s). */
    suspend fun checkUpdate(context: Context): UpdateInfo = withContext(Dispatchers.IO) {
        val current = appVersionName(context)
        try {
            val conn = (URL(UPDATE_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "TuVanBan-Android")
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext UpdateInfo(
                        currentVersion = current,
                        error = "GitHub trả mã ${conn.responseCode}",
                    )
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val rel = JSONObject(body)
                val tag = rel.optString("tag_name", "").trim()
                val latest = parseSemver(tag)
                val signatureMismatch = isReleaseSignedBuild(context) == false
                if (latest == null) {
                    return@withContext UpdateInfo(
                        version = tag,
                        currentVersion = current,
                        error = "Không đọc được số phiên bản bản mới.",
                    )
                }
                val assets = rel.optJSONArray("assets")
                var apkUrl = ""
                var apkName = ""
                var apkSize = -1L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        val url = a.optString("browser_download_url", "")
                        if (name.lowercase().endsWith(".apk") && url.isNotEmpty()) {
                            apkUrl = url
                            apkName = name
                            apkSize = a.optLong("size", -1)
                            break
                        }
                    }
                }
                if (apkUrl.isEmpty()) {
                    return@withContext UpdateInfo(
                        version = tag,
                        currentVersion = current,
                        noApk = true,
                        signatureMismatch = signatureMismatch,
                    )
                }
                if (!isAllowedApkUrl(apkUrl)) {
                    return@withContext UpdateInfo(
                        version = tag,
                        currentVersion = current,
                        error = "Link tải APK không đúng địa chỉ GitHub Releases.",
                    )
                }
                val newer = compareSemver(tag, current.ifEmpty { "0" }) > 0
                if (!newer) {
                    return@withContext UpdateInfo(
                        version = tag,
                        currentVersion = current,
                        signatureMismatch = signatureMismatch,
                    )
                }
                return@withContext UpdateInfo(
                    version = tag,
                    currentVersion = current,
                    available = !signatureMismatch,
                    signatureMismatch = signatureMismatch,
                    url = apkUrl,
                    size = apkSize,
                    fileName = apkName,
                )
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UpdateInfo(currentVersion = current, error = e.message ?: "Lỗi mạng")
        }
    }

    // ====================================================================== tải + cài đặt

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun cleanFileName(name: String): String =
        name.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    /** Bắt đầu tải APK bằng DownloadManager. Trả downloadId, null khi lỗi. */
    fun startApkDownload(context: Context, url: String, fileName: String, expectedSize: Long): Long? {
        val cleanUrl = url.trim()
        val cleanName = cleanFileName(fileName)
        if (cleanUrl.isEmpty() || cleanName.isEmpty() || !cleanName.endsWith(".apk")) return null
        if (!isAllowedApkUrl(cleanUrl)) return null
        return try {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            if (dir != null && !dir.exists()) dir.mkdirs()
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return null
            val req = DownloadManager.Request(Uri.parse(cleanUrl)).apply {
                setTitle("Tủ văn bản — bản cập nhật")
                setDescription("Đang tải bản cập nhật…")
                setMimeType("application/vnd.android.package-archive")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, cleanName)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(false)
            }
            val id = dm.enqueue(req)
            prefs(context).edit()
                .putLong(KEY_DL_ID, id)
                .putString(KEY_DL_FILE, cleanName)
                .putLong(KEY_DL_SIZE, expectedSize)
                .apply()
            id
        } catch (e: Exception) {
            null
        }
    }

    data class DownloadStatus(val ok: Boolean, val size: Long = 0, val error: String = "")

    /** Trạng thái 1 lượt tải trong DownloadManager. */
    fun getApkDownloadStatus(context: Context, downloadId: Long): DownloadStatus {
        return try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: return DownloadStatus(false, error = "no_dm")
            val q = DownloadManager.Query().setFilterById(downloadId)
            dm.query(q)?.use { c ->
                if (!c.moveToFirst()) return DownloadStatus(false, error = "not_found")
                val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val downloaded = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val size = if (total > 0) total else downloaded
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus(true, size = size)
                    DownloadManager.STATUS_FAILED -> {
                        val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                        DownloadStatus(false, size = size, error = "failed_$reason")
                    }
                    else -> DownloadStatus(false, size = size, error = "in_progress")
                }
            } ?: DownloadStatus(false, error = "not_found")
        } catch (e: Exception) {
            DownloadStatus(false, error = e.message ?: "error")
        }
    }

    private fun clearPendingDownload(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /** Lượt tải đang chờ (downloadId, fileName, expectedSize) — null khi không có. */
    private fun pendingDownload(context: Context): Triple<Long, String, Long>? {
        val p = prefs(context)
        val id = p.getLong(KEY_DL_ID, -1)
        val file = p.getString(KEY_DL_FILE, null) ?: return null
        if (id < 0 || file.isEmpty()) return null
        return Triple(id, file, p.getLong(KEY_DL_SIZE, -1))
    }

    private fun pendingVersion(context: Context): String =
        prefs(context).getString(KEY_DL_VERSION, "") ?: ""

    /** Mở trình cài đặt hệ thống cho file APK đã tải (qua FileProvider). */
    fun installApk(context: Context, fileName: String): Boolean {
        val cleanName = cleanFileName(fileName)
        return try {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return false
            val apk = File(dir, cleanName)
            if (!apk.exists() || apk.length() == 0L) return false
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Chạy cập nhật: kiểm tra (nếu chưa có info), kiểm tra chữ ký, dùng lại
     * file đã tải sẵn nếu đúng bản, kiểm tra quyền cài đặt, rồi tải bằng
     * DownloadManager. Tải xong thì MainActivity gọi
     * AppViewModel.onApkDownloadComplete() để mở trình cài đặt.
     */
    suspend fun installUpdate(
        context: Context,
        cachedInfo: UpdateInfo?,
        onStatus: (String) -> Unit,
    ): Boolean {
        var info = cachedInfo
        if (info == null || !info.available) {
            onStatus("Đang kiểm tra…")
            info = checkUpdate(context)
        }
        if (info.error.isNotEmpty()) {
            onStatus("Không kiểm tra được: ${info.error}")
            return false
        }
        if (info.signatureMismatch) {
            onStatus(
                "Bản đang cài được ký bằng khóa khác với bản phát hành. " +
                    "Sao lưu dữ liệu rồi gỡ app, cài bản release một lần — " +
                    "sau đó mới cập nhật trong app được.",
            )
            return false
        }
        if (info.noApk) {
            onStatus("Chưa có bản APK mới.")
            return false
        }
        if (!info.available) {
            onStatus("Đã dùng bản mới nhất (${info.currentVersion}).")
            return false
        }
        // Đã tải sẵn đúng file bản này rồi thì cài luôn, khỏi tải lại.
        val pending = pendingDownload(context)
        if (pending != null && pendingVersion(context) == info.version && pending.second == info.fileName) {
            val st = getApkDownloadStatus(context, pending.first)
            if (st.ok && st.size > 0 && (info.size < 0 || st.size == info.size)) {
                onStatus("Đã tải xong bản ${info.version} — đang mở trình cài đặt…")
                if (installApk(context, pending.second)) {
                    onStatus("Đã mở trình cài đặt — bấm Cài đặt để cập nhật, dữ liệu được giữ nguyên.")
                    return true
                }
            }
        }
        // Quyền cài đặt ứng dụng không xác định (Android 8+, cấp 1 lần).
        if (!canInstallUnknownApps(context)) {
            onStatus("Hãy bật \"Cho phép cài đặt ứng dụng không xác định\" cho Tủ văn bản rồi bấm Cập nhật ngay lại.")
            openUnknownAppSourcesSettings(context)
            return false
        }
        onStatus("Đang tải bản ${info.version}…")
        val id = startApkDownload(context, info.url, info.fileName, info.size)
        if (id == null) {
            onStatus("Không tải được bản cập nhật.")
            return false
        }
        prefs(context).edit().putString(KEY_DL_VERSION, info.version).apply()
        return true // tải xong sẽ gọi onApkDownloadComplete rồi tự mở trình cài đặt
    }

    /**
     * Xử lý khi DownloadManager báo tải xong (MainActivity gọi qua
     * AppViewModel.onApkDownloadComplete). Kiểm tra kích thước file tải về
     * khớp với asset trên GitHub rồi mở trình cài đặt.
     */
    fun finishDownload(context: Context, downloadId: Long): DownloadFinish {
        val pending = pendingDownload(context) ?: return DownloadFinish.Ignored
        if (pending.first != downloadId) return DownloadFinish.Ignored
        val st = getApkDownloadStatus(context, downloadId)
        if (!st.ok) {
            if (st.error == "in_progress") return DownloadFinish.Ignored
            clearPendingDownload(context)
            return DownloadFinish.Done("Tải bản cập nhật lỗi (${st.error}). Bấm Cập nhật ngay để thử lại.")
        }
        val expected = pending.third
        if (st.size <= 0 || (expected > 0 && st.size != expected)) {
            clearPendingDownload(context)
            return DownloadFinish.Done("File tải về không đủ — bấm Cập nhật ngay để tải lại.")
        }
        return if (installApk(context, pending.second)) {
            DownloadFinish.Done("Đã mở trình cài đặt — bấm Cài đặt để cập nhật, dữ liệu được giữ nguyên.")
        } else {
            DownloadFinish.Done("Không mở được trình cài đặt.")
        }
    }
}
