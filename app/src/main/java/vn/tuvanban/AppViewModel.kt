package vn.tuvanban

import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

enum class SortOrder(val label: String) {
    UPDATED_DESC("Mới cập nhật"),
    DATE_DESC("Ngày ban hành (mới nhất)"),
    DATE_ASC("Ngày ban hành (cũ nhất)"),
    CODE_ASC("Số / ký hiệu (A–Z)"),
    TITLE_ASC("Tên văn bản (A–Z)"),
}

sealed interface Screen {
    object Home : Screen
    data class Detail(val id: String) : Screen
    data class Edit(val id: String?) : Screen
    object Trash : Screen
    object Categories : Screen
    object Backup : Screen
    object OcrCheck : Screen
}

class Draft(
    val id: String?,
    val code: String,
    val title: String,
    val type: String,
    val field: String,
    val issuer: String,
    val signer: String,
    val position: String,
    val date: String, // dd/MM/yyyy
    val note: String,
    val newFile: Uri?,
    val removeFile: Boolean,
)

private data class FilterState(
    val tab: Int,
    val query: String,
    val type: String,
    val field: String,
    val issuer: String,
    val year: String,
    val sort: SortOrder,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val repo = DocRepository(app, TvbDatabase.get(app))

    // ---- bản quyền ----
    private val machineTag: ByteArray = License.machineTag(
        Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown",
    )
    val machineCode: String = License.machineCode(machineTag)
    var licensed by mutableStateOf(false)
        private set
    var licenseText by mutableStateOf("")
        private set
    var activationError by mutableStateOf("")
        private set

    // ---- điều hướng / bộ lọc ----
    val stack = mutableStateListOf<Screen>(Screen.Home)
    var tab by mutableStateOf(0) // 0 tất cả, 1 quan trọng, 2 thường dùng, 3 khác
    var query by mutableStateOf("")
    var fType by mutableStateOf("")
    var fField by mutableStateOf("")
    var fIssuer by mutableStateOf("")
    var fYear by mutableStateOf("")
    var sortOrder by mutableStateOf(SortOrder.UPDATED_DESC)

    // ---- thông báo ----
    var toast by mutableStateOf<String?>(null)
    var infoDialog by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set
    var ocrBusy by mutableStateOf(false)
        private set
    var lastBackupMs by mutableStateOf(store.readLastBackupEpochMs())
        private set
    var backupReminderDismissed by mutableStateOf(false)

    // ---- cập nhật phiên bản trong app (AppUpdater, như QLHS Android) ----
    var updateStatus by mutableStateOf("Chưa kiểm tra.")
        private set
    var updateInfo by mutableStateOf<AppUpdater.UpdateInfo?>(null)
        private set
    var updateBusy by mutableStateOf(false)
        private set

    // ---- dữ liệu Room (luồng, không load hết vào RAM) ----
    val types: StateFlow<List<String>> = repo.typesFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val fields: StateFlow<List<String>> = repo.fieldsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val trashDocs: StateFlow<List<Doc>> = repo.trashFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val docCount: StateFlow<Int> = repo.docCountFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val trashCount: StateFlow<Int> = repo.trashCountFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val issuersList: StateFlow<List<String>> = repo.issuersFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val yearsList: StateFlow<List<String>> = repo.yearsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val allRelations: StateFlow<List<Relation>> = repo.relationsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val typeUsage: StateFlow<Map<String, Int>> = repo.typeUsageFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    private val fieldUsage: StateFlow<Map<String, Int>> = repo.fieldUsageFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * Danh sách văn bản theo trang (50/trang, tải thêm khi kéo). Lọc / tìm /
     * sắp xếp chạy bằng SQL trong Room, không lọc hết trong RAM. Debounce
     * 200ms để gõ tìm kiếm không tạo query mới mỗi ký tự.
     */
    val pagedDocs: Flow<PagingData<Doc>> =
        snapshotFlow { FilterState(tab, query.trim(), fType, fField, fIssuer, fYear, sortOrder) }
            .debounce(200)
            .distinctUntilChanged()
            .flatMapLatest { f ->
                repo.pagedDocs(f.tab, f.type, f.field, f.issuer, f.year, foldVi(f.query), f.sort)
            }
            .cachedIn(viewModelScope)

    init {
        store.readLicense()?.let { applyLicense(it, silent = true) }
        // Chuyển dữ liệu cũ (data.json) sang Room 1 lần duy nhất, chạy nền.
        // Màn hình danh sách sẽ tự làm mới khi Room có dữ liệu.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repo.migrateIfNeeded() }
        }
    }

    // ====================================================================== cập nhật phiên bản

    /** Nút "Kiểm tra cập nhật": hỏi GitHub Releases xem có bản mới không. */
    fun checkUpdate() {
        if (updateBusy) return
        viewModelScope.launch {
            updateBusy = true
            updateStatus = "Đang kiểm tra…"
            try {
                val info = AppUpdater.checkUpdate(getApplication())
                updateInfo = if (info.available) info else null
                updateStatus = when {
                    info.error.isNotEmpty() -> "Không kiểm tra được: ${info.error}"
                    info.signatureMismatch ->
                        "Bản đang cài được ký bằng khóa khác với bản phát hành. " +
                            "Sao lưu dữ liệu rồi gỡ app, cài bản release một lần — " +
                            "sau đó mới cập nhật trong app được."
                    info.noApk -> "Chưa có bản APK mới."
                    info.available -> "Có bản mới: ${info.version} (đang dùng ${info.currentVersion})."
                    else -> "Đã dùng bản mới nhất (${info.currentVersion})."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateStatus = "Không kiểm tra được: ${e.message ?: "Lỗi mạng"}"
            } finally {
                updateBusy = false
            }
        }
    }

    /** Nút "Cập nhật ngay": tải APK bản mới rồi mở trình cài đặt. */
    fun installUpdate() {
        if (updateBusy) return
        viewModelScope.launch {
            updateBusy = true
            try {
                AppUpdater.installUpdate(getApplication(), updateInfo) { updateStatus = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateStatus = "Không cập nhật được: ${e.message ?: "Lỗi không rõ"}"
            } finally {
                updateBusy = false
            }
        }
    }

    /** DownloadManager báo tải APK xong (MainActivity gọi). */
    fun onApkDownloadComplete(downloadId: Long) {
        viewModelScope.launch {
            when (val res = AppUpdater.finishDownload(getApplication(), downloadId)) {
                is AppUpdater.DownloadFinish.Done -> updateStatus = res.statusText
                AppUpdater.DownloadFinish.Ignored -> {}
            }
        }
    }

    private fun applyLicense(key: String, silent: Boolean): Boolean {
        return when (val r = License.verify(key, machineTag)) {
            is License.Result.Ok -> {
                licensed = true
                licenseText = "Đã kích hoạt (hạn dùng: ${License.expiryText(r.info)})"
                if (!silent) store.writeLicense(key)
                true
            }
            is License.Result.Fail -> {
                if (!silent) activationError = r.message
                false
            }
        }
    }

    fun activate(key: String) {
        activationError = ""
        applyLicense(key, silent = false)
    }

    // ---------------------------------------------------------------- điều hướng

    fun push(s: Screen) {
        stack.add(s)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.size - 1) else if (tab != 0) tab = 0
    }

    fun canGoBack() = stack.size > 1 || tab != 0

    fun docFlow(id: String): Flow<Doc?> = repo.docFlow(id)

    /** Liên kết của 1 văn bản, kèm văn bản ở đầu kia (đã tra cứu qua Room). */
    fun relationsForDoc(docId: String): Flow<List<Triple<Doc, String, Relation>>> =
        allRelations.flatMapLatest { rels ->
            flow {
                val out = mutableListOf<Triple<Doc, String, Relation>>()
                for (r in rels.filter { it.from == docId || it.to == docId }) {
                    val isOut = r.from == docId
                    val other = repo.getDoc(if (isOut) r.to else r.from) ?: continue
                    val base = relLabel(r.type)
                    val label = if (isOut) base else "Được ${base.lowercase()}"
                    out.add(Triple(other, label, r))
                }
                emit(out)
            }
        }

    suspend fun getDoc(id: String): Doc? = repo.getDoc(id)

    // ---------------------------------------------------------------- dữ liệu

    fun clearFilters() {
        query = ""; fType = ""; fField = ""; fIssuer = ""; fYear = ""; sortOrder = SortOrder.UPDATED_DESC
    }

    fun hasActiveFilters(): Boolean =
        query.isNotEmpty() || fType.isNotEmpty() || fField.isNotEmpty() || fIssuer.isNotEmpty() || fYear.isNotEmpty() || sortOrder != SortOrder.UPDATED_DESC

    fun needsBackupReminder(): Boolean {
        if (backupReminderDismissed || docCount.value == 0) return false
        val last = lastBackupMs ?: return docCount.value >= 5
        val days = (System.currentTimeMillis() - last) / 86_400_000L
        return days >= 30
    }

    fun lastBackupText(): String {
        val ms = lastBackupMs ?: return "Chưa từng sao lưu"
        val date = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return isoToVn(date.toString()).ifEmpty { "Đã sao lưu" }
    }

    fun toggleStar(id: String) {
        viewModelScope.launch { runCatching { repo.toggleStarred(id) } }
    }

    fun toggleFrequent(id: String) {
        viewModelScope.launch { runCatching { repo.toggleFrequent(id) } }
    }

    suspend fun findDuplicate(code: String, exceptId: String?): Doc? =
        repo.findDuplicate(code, exceptId)

    suspend fun searchCandidates(excludeId: String, keyword: String): List<Doc> =
        repo.searchCandidates(excludeId, foldVi(keyword.trim()))

    fun saveDoc(dr: Draft, onDone: () -> Unit, onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            val id = dr.id ?: newId("doc")
            var att: Pair<String, String>? = null
            if (dr.newFile != null) {
                att = withContext(Dispatchers.IO) { runCatching { store.saveAttachmentFromUri(id, dr.newFile) }.getOrNull() }
                if (att == null) {
                    toast = "Không lưu được file đính kèm"
                    onError("Không lưu được file đính kèm. Hãy thử chọn lại file.")
                    return@launch
                }
            } else if (dr.removeFile) {
                withContext(Dispatchers.IO) { store.deleteAttachment(id) }
            }
            val iso = vnToIso(dr.date) ?: ""
            val attFinal = att
            try {
                val old = repo.getDoc(id)
                var doc = (old ?: Doc(id = id)).copy(
                    code = dr.code.trim(), title = dr.title.trim(), type = dr.type, field = dr.field, date = iso,
                    issuer = dr.issuer.trim(), signer = dr.signer.trim(), position = dr.position.trim(),
                    note = dr.note.trim(), updatedAt = nowIso(),
                )
                if (attFinal != null) doc = doc.copy(hasFile = true, fileName = attFinal.first, fileType = attFinal.second)
                else if (dr.removeFile) doc = doc.copy(hasFile = false, fileName = null, fileType = null)
                repo.upsertDoc(doc)
            } catch (e: Exception) {
                toast = "Lỗi lưu dữ liệu: ${e.message ?: "không rõ nguyên nhân"}"
                onError("Lỗi lưu dữ liệu: ${e.message ?: "không rõ nguyên nhân"}")
                return@launch
            }
            toast = "Đã lưu văn bản"
            onDone()
        }
    }

    fun trashDoc(id: String) {
        viewModelScope.launch { runCatching { repo.moveToTrash(id) } }
    }

    fun restoreDoc(id: String) {
        viewModelScope.launch { runCatching { repo.restoreFromTrash(id) } }
    }

    fun purgeDoc(id: String) {
        viewModelScope.launch { runCatching { repo.purgeDoc(id) } }
    }

    fun emptyTrash() {
        viewModelScope.launch { runCatching { repo.emptyTrash() } }
    }

    // ---- danh mục ----

    fun addCategory(isType: Boolean, name: String): Boolean {
        val v = name.trim()
        if (v.isEmpty()) return false
        val list = if (isType) types.value else fields.value
        if (list.any { it.equals(v, ignoreCase = true) }) return false
        viewModelScope.launch { runCatching { repo.addCategory(isType, v) } }
        return true
    }

    fun renameCategory(isType: Boolean, old: String, new: String): Boolean {
        val v = new.trim()
        if (v.isEmpty() || v == old) return true
        val list = if (isType) types.value else fields.value
        if (list.any { it.equals(v, ignoreCase = true) }) return false
        viewModelScope.launch { runCatching { repo.renameCategory(isType, old, v) } }
        return true
    }

    fun deleteCategory(isType: Boolean, name: String) {
        viewModelScope.launch { runCatching { repo.deleteCategory(isType, name) } }
    }

    fun usageCount(isType: Boolean, name: String): Int =
        (if (isType) typeUsage.value else fieldUsage.value)[name] ?: 0

    // ---- liên kết ----

    fun addRelation(from: String, to: String, type: String): Boolean {
        if (from == to) return false
        if (allRelations.value.any { it.from == from && it.to == to && it.type == type }) return false
        viewModelScope.launch { runCatching { repo.addRelation(from, to, type) } }
        return true
    }

    fun removeRelation(id: String) {
        viewModelScope.launch { runCatching { repo.removeRelation(id) } }
    }

    // ---- tệp đính kèm ----

    fun attachmentFile(doc: Doc) = store.exportToCache(doc)

    fun displayName(uri: Uri): String = store.displayName(uri) ?: "tep_dinh_kem"

    fun saveAttachmentTo(doc: Doc, uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val a = store.readAttachment(doc) ?: error("missing")
                    getApplication<Application>().contentResolver.openOutputStream(uri)!!.use { it.write(a.bytes) }
                }.isSuccess
            }
            toast = if (ok) "Đã lưu file" else "Không lưu được file"
        }
    }

    // ---- nhận diện nội dung file (OCR) ----

    /**
     * Sao chép file user chọn (URI) sang cache để nhận diện. Lỗi ở bước này
     * (quyền bị thu hồi, copy hỏng, file 0 byte) phải báo lỗi RIÊNG rõ ràng
     * — trước đây nó rơi vào message chung "Không nhận diện được file này"
     * nên không biết là file hỏng hay engine lỗi.
     */
    private fun copyUriToCache(app: Application, uri: Uri, name: String): File {
        val tmp = File(app.cacheDir, "ocr_src." + name.substringAfterLast('.', "bin"))
        val input = try {
            app.contentResolver.openInputStream(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        } ?: error("Không mở được file đã chọn (quyền truy cập đã bị thu hồi). Hãy chọn lại file.")
        try {
            input.use { i -> tmp.outputStream().use { i.copyTo(it) } }
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            error("Không sao chép được file đã chọn (${translateOcrReason(e)}). Hãy thử chọn lại file.")
        }
        if (!tmp.exists() || tmp.length() == 0L) {
            tmp.delete()
            error("File đã chọn trống (0 byte) nên không đọc được. Hãy kiểm tra file còn mở được không.")
        }
        return tmp
    }

    /** Đọc file vừa chọn (chưa lưu) rồi tách thông tin. */
    fun analyzeUri(uri: Uri, onDone: (Result<Analysis>) -> Unit) {
        viewModelScope.launch {
            ocrBusy = true
            val app = getApplication<Application>()
            val name = runCatching { store.displayName(uri) }.getOrNull() ?: "tep"
            var kept: String? = null
            val res = runCatching {
                val f = withContext(Dispatchers.IO) { copyUriToCache(app, uri, name) }
                try {
                    Extractor.analyze(app, f, name, types.value, issuersList.value)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Giữ lại bản copy để màn chẩn đoán thử lại được mà không
                    // cần chọn lại file (file mới chọn chưa lưu nên không còn
                    // ở đâu khác sau khi bản copy này bị xóa).
                    kept = withContext(Dispatchers.IO) { keepFailedCopy(app, f, name) }
                    throw e
                } finally {
                    f.delete()
                }
            }
            // Ghi lại lỗi gần nhất (tên file + giai đoạn + lý do từng engine
            // + kết quả bước text layer) để màn Kiểm tra nhận diện hiện ra
            // cho user chụp gửi lại.
            res.onFailure { OcrFailureLog.recordError(app, name, it, keptFile = kept, layerInfo = Extractor.lastLayerInfo.takeIf { s -> s.isNotEmpty() }) }
            ocrBusy = false
            onDone(res)
        }
    }

    /** Đọc lại file đã đính kèm của một văn bản. */
    fun analyzeExisting(doc: Doc, onDone: (Result<Analysis>) -> Unit) {
        viewModelScope.launch {
            ocrBusy = true
            val app = getApplication<Application>()
            val res = runCatching {
                val fileName = doc.fileName ?: error("Văn bản chưa có file đính kèm.")
                val f = store.attachFile(doc.id, fileName)
                if (!f.exists()) error("Không tìm thấy file đính kèm.")
                Extractor.analyze(app, f, fileName, types.value, issuersList.value)
            }
            res.onFailure { OcrFailureLog.recordError(app, doc.fileName ?: "tep", it, docId = doc.id, layerInfo = Extractor.lastLayerInfo.takeIf { s -> s.isNotEmpty() }) }
            ocrBusy = false
            onDone(res)
        }
    }

    /**
     * Thử nhận diện trên 1 file PDF user chọn — chạy pipeline từng bước
     * (text layer → Tesseract → ML Kit) để xem gãy ở bước nào. Kết quả
     * từng bước trả về qua onDone; bản thân lần thử này KHÔNG ghi vào
     * "lỗi nhận diện gần nhất" (đó là chỗ của lần nhận diện thật).
     */
    fun probeOcrFile(uri: Uri, forceOcr: Boolean = false, onDone: (Result<List<OcrProbeStep>>) -> Unit) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val name = runCatching { store.displayName(uri) }.getOrNull() ?: "tep"
            val res = runCatching {
                val f = withContext(Dispatchers.IO) { copyUriToCache(app, uri, name) }
                try {
                    runOcrProbe(app, f, name, forceOcr)
                } finally {
                    f.delete()
                }
            }
            onDone(res)
        }
    }

    /**
     * Giữ lại bản copy của file vừa nhận diện lỗi để màn chẩn đoán thử lại
     * được mà không cần chọn lại file. Chỉ giữ 1 file mới nhất (xóa bản cũ).
     * Trả tên file đã giữ, null nếu giữ không được. Không ném lỗi.
     */
    private fun keepFailedCopy(app: Application, f: File, name: String): String? {
        return try {
            val ext = name.substringAfterLast('.', "bin").lowercase()
                .takeIf { it.isNotEmpty() && it.length <= 10 && it.all { c -> c.isLetterOrDigit() } } ?: "bin"
            app.filesDir.listFiles()?.filter { it.name.startsWith("ocr_last_failed.") }?.forEach { it.delete() }
            val kept = File(app.filesDir, "ocr_last_failed.$ext")
            if (!f.renameTo(kept)) {
                f.copyTo(kept, overwrite = true)
                f.delete()
            }
            kept.name.takeIf { kept.exists() && kept.length() > 0 }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * File của lần lỗi gần nhất còn lấy được để thử lại (bản copy giữ lại,
     * hoặc file đính kèm của văn bản đã lưu). Chỉ nhận file PDF (probe chỉ
     * thử được PDF). Null khi không còn file nào.
     */
    fun resolveLastFailedFile(err: LastOcrError): Pair<File, String>? {
        val app = getApplication<Application>()
        if (err.fileName.endsWith(".pdf", ignoreCase = true)) {
            if (err.keptFile.isNotEmpty()) {
                val f = File(app.filesDir, err.keptFile)
                if (f.exists() && f.length() > 0) return f to err.fileName
            }
            if (err.docId.isNotEmpty()) {
                val f = store.attachFile(err.docId, err.fileName)
                if (f.exists() && f.length() > 0) return f to err.fileName
            }
        }
        return null
    }

    /** Thử nhận diện lại file của lần lỗi gần nhất, không cần chọn lại. */
    fun probeLastFailed(err: LastOcrError, forceOcr: Boolean = false, onDone: (Result<List<OcrProbeStep>>) -> Unit) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val res = runCatching {
                val (f, name) = resolveLastFailedFile(err)
                    ?: error("Không còn file của lần lỗi gần nhất để thử lại. Hãy chọn file để thử.")
                runOcrProbe(app, f, name, forceOcr)
            }
            onDone(res)
        }
    }

    // ---- sao lưu / khôi phục ----

    fun exportBackup(uri: Uri, zip: Boolean) {
        viewModelScope.launch {
            busy = true
            val snapshot = withContext(Dispatchers.IO) { runCatching { repo.snapshot() }.getOrNull() }
            val ok = snapshot != null && withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri)!!.use { out ->
                        if (zip) store.exportZip(snapshot, out) else store.exportJson(snapshot, out)
                    }
                }.isSuccess
            }
            busy = false
            if (ok && snapshot != null) {
                val now = System.currentTimeMillis()
                lastBackupMs = now
                backupReminderDismissed = false
                withContext(Dispatchers.IO) { runCatching { store.writeLastBackupEpochMs(now) } }
                infoDialog = "Đã sao lưu ${snapshot.docs.size} văn bản + ${snapshot.trash.size} trong thùng rác."
            } else {
                infoDialog = "Sao lưu thất bại."
            }
        }
    }

    fun importBackup(uri: Uri, mode: ImportMode) {
        viewModelScope.launch {
            busy = true
            val cur = withContext(Dispatchers.IO) { runCatching { repo.snapshot() }.getOrElse { Data() } }
            val res = withContext(Dispatchers.IO) { runCatching { store.import(cur, uri, mode) } }
            busy = false
            res.onSuccess { r ->
                withContext(Dispatchers.IO) { runCatching { repo.replaceAll(r.data) } }
                var msg = "Khôi phục hoàn tất!\n\nĐã thêm: ${r.added} văn bản"
                if (r.skipped > 0) msg += "\nBỏ qua do trùng: ${r.skipped} văn bản"
                if (r.trash > 0) msg += "\nThùng rác: ${r.trash} văn bản"
                infoDialog = msg
            }.onFailure { e ->
                infoDialog = "Không thể khôi phục. File có thể bị hỏng hoặc không đúng định dạng Tủ văn bản.\n\n${e.message ?: ""}"
            }
        }
    }
}
