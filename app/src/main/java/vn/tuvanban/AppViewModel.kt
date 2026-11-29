package vn.tuvanban

import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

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

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val saver = Executors.newSingleThreadExecutor()

    var data by mutableStateOf(store.load())
        private set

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

    init {
        store.readLicense()?.let { applyLicense(it, silent = true) }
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

    fun docById(id: String): Doc? = data.docs.firstOrNull { it.id == id }

    // ---------------------------------------------------------------- dữ liệu

    private fun commit(newData: Data) {
        val d = newData.syncCategories()
        data = d
        saver.execute {
            try {
                store.save(d)
            } catch (e: Exception) {
                viewModelScope.launch {
                    toast = "Lỗi lưu dữ liệu: ${e.message ?: "không rõ nguyên nhân"}"
                }
            }
        }
    }

    private fun mutate(f: (Data) -> Data) = commit(f(data))

    private val searchIndex by derivedStateOf {
        data.docs.associate { it.id to haystack(it) }
    }

    val issuersList: List<String> by derivedStateOf { data.issuers() }
    val yearsList: List<String> by derivedStateOf { data.years() }

    val filteredDocs: List<Doc> by derivedStateOf { filtered() }

    fun filtered(): List<Doc> {
        val kw = foldVi(query.trim())
        val idx = searchIndex
        val base = data.docs.filter { d ->
            (tab != 1 || d.starred) &&
                (tab != 2 || d.frequent) &&
                (fType.isEmpty() || d.type == fType) &&
                (fField.isEmpty() || d.field == fField) &&
                (fIssuer.isEmpty() || d.issuer == fIssuer) &&
                (fYear.isEmpty() || d.date.startsWith(fYear)) &&
                (kw.isEmpty() || (idx[d.id] ?: "").contains(kw))
        }
        return when (sortOrder) {
            SortOrder.UPDATED_DESC -> base
            SortOrder.DATE_DESC -> base.sortedWith(compareByDescending<Doc> { it.date.ifEmpty { "0000-00-00" } }.thenByDescending { it.updatedAt })
            SortOrder.DATE_ASC -> base.sortedWith(compareBy<Doc> { it.date.ifEmpty { "9999-99-99" } }.thenByDescending { it.updatedAt })
            SortOrder.CODE_ASC -> base.sortedBy { foldVi(it.code).ifEmpty { "zzzz" } }
            SortOrder.TITLE_ASC -> base.sortedBy { foldVi(it.title) }
        }
    }

    fun clearFilters() {
        query = ""; fType = ""; fField = ""; fIssuer = ""; fYear = ""; sortOrder = SortOrder.UPDATED_DESC
    }

    fun hasActiveFilters(): Boolean =
        query.isNotEmpty() || fType.isNotEmpty() || fField.isNotEmpty() || fIssuer.isNotEmpty() || fYear.isNotEmpty() || sortOrder != SortOrder.UPDATED_DESC

    fun needsBackupReminder(): Boolean {
        if (backupReminderDismissed || data.docs.isEmpty()) return false
        val last = lastBackupMs ?: return data.docs.size >= 5
        val days = (System.currentTimeMillis() - last) / 86_400_000L
        return days >= 30
    }

    fun lastBackupText(): String {
        val ms = lastBackupMs ?: return "Chưa từng sao lưu"
        val date = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return isoToVn(date.toString()).ifEmpty { "Đã sao lưu" }
    }

    fun toggleStar(id: String) = mutate { d -> d.copy(docs = d.docs.map { if (it.id == id) it.copy(starred = !it.starred) else it }) }
    fun toggleFrequent(id: String) = mutate { d -> d.copy(docs = d.docs.map { if (it.id == id) it.copy(frequent = !it.frequent) else it }) }

    fun findDuplicate(code: String, exceptId: String?): Doc? {
        val c = code.trim().lowercase()
        if (c.isEmpty()) return null
        return data.docs.firstOrNull { it.code.trim().lowercase() == c && it.id != exceptId }
    }

    fun saveDoc(dr: Draft, onDone: () -> Unit) {
        viewModelScope.launch {
            val id = dr.id ?: newId("doc")
            var att: Pair<String, String>? = null
            if (dr.newFile != null) {
                att = withContext(Dispatchers.IO) { runCatching { store.saveAttachmentFromUri(id, dr.newFile) }.getOrNull() }
                if (att == null) {
                    toast = "Không lưu được file đính kèm"
                    return@launch
                }
            } else if (dr.removeFile) {
                withContext(Dispatchers.IO) { store.deleteAttachment(id) }
            }
            val iso = vnToIso(dr.date) ?: ""
            val attFinal = att
            mutate { d ->
                val old = d.docs.firstOrNull { it.id == id }
                var doc = (old ?: Doc(id = id)).copy(
                    code = dr.code.trim(), title = dr.title.trim(), type = dr.type, field = dr.field, date = iso,
                    issuer = dr.issuer.trim(), signer = dr.signer.trim(), position = dr.position.trim(),
                    note = dr.note.trim(), updatedAt = nowIso(),
                )
                if (attFinal != null) doc = doc.copy(hasFile = true, fileName = attFinal.first, fileType = attFinal.second)
                else if (dr.removeFile) doc = doc.copy(hasFile = false, fileName = null, fileType = null)
                val docs = if (old != null) d.docs.map { if (it.id == id) doc else it } else listOf(doc) + d.docs
                d.copy(docs = docs)
            }
            toast = "Đã lưu văn bản"
            onDone()
        }
    }

    fun trashDoc(id: String) = mutate { d ->
        val doc = d.docs.firstOrNull { it.id == id } ?: return@mutate d
        d.copy(docs = d.docs.filter { it.id != id }, trash = listOf(doc.copy(deletedAt = nowIso())) + d.trash)
    }

    fun restoreDoc(id: String) = viewModelScope.launch {
        val doc = data.trash.firstOrNull { it.id == id } ?: return@launch
        var restored = doc.copy(deletedAt = null)
        if (data.docs.any { it.id == restored.id }) {
            val nid = newId("doc")
            withContext(Dispatchers.IO) {
                store.readAttachment(restored)?.let { store.saveAttachmentBytes(nid, it.name, it.bytes) }
            }
            restored = restored.copy(id = nid)
        }
        mutate { d -> d.copy(trash = d.trash.filter { it.id != id }, docs = listOf(restored) + d.docs) }
    }

    fun purgeDoc(id: String) {
        store.deleteAttachment(id)
        mutate { d -> d.copy(trash = d.trash.filter { it.id != id }) }
    }

    fun emptyTrash() {
        data.trash.forEach { store.deleteAttachment(it.id) }
        mutate { d -> d.copy(trash = emptyList()) }
    }

    // ---- danh mục ----

    fun addCategory(isType: Boolean, name: String): Boolean {
        val v = name.trim()
        if (v.isEmpty()) return false
        val list = if (isType) data.types else data.fields
        if (list.any { it.lowercase() == v.lowercase() }) return false
        mutate { d -> if (isType) d.copy(types = d.types + v) else d.copy(fields = d.fields + v) }
        return true
    }

    fun renameCategory(isType: Boolean, old: String, new: String): Boolean {
        val v = new.trim()
        if (v.isEmpty() || v == old) return true
        val list = if (isType) data.types else data.fields
        if (list.any { it.lowercase() == v.lowercase() }) return false
        mutate { d ->
            if (isType) d.copy(types = d.types.map { if (it == old) v else it }, docs = d.docs.map { if (it.type == old) it.copy(type = v) else it })
            else d.copy(fields = d.fields.map { if (it == old) v else it }, docs = d.docs.map { if (it.field == old) it.copy(field = v) else it })
        }
        return true
    }

    fun deleteCategory(isType: Boolean, name: String) = mutate { d ->
        if (isType) d.copy(types = d.types.filter { it != name }, docs = d.docs.map { if (it.type == name) it.copy(type = "") else it })
        else d.copy(fields = d.fields.filter { it != name }, docs = d.docs.map { if (it.field == name) it.copy(field = "") else it })
    }

    fun usageCount(isType: Boolean, name: String) = data.docs.count { (if (isType) it.type else it.field) == name }

    // ---- liên kết ----

    fun addRelation(from: String, to: String, type: String): Boolean {
        if (from == to) return false
        if (data.relations.any { it.from == from && it.to == to && it.type == type }) return false
        mutate { d -> d.copy(relations = d.relations + Relation(newId("rel"), from, to, type, nowIso())) }
        return true
    }

    fun removeRelation(id: String) = mutate { d -> d.copy(relations = d.relations.filter { it.id != id }) }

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

    /** Đọc file vừa chọn (chưa lưu) rồi tách thông tin. */
    fun analyzeUri(uri: Uri, onDone: (Result<Analysis>) -> Unit) {
        viewModelScope.launch {
            ocrBusy = true
            val res = runCatching {
                val app = getApplication<Application>()
                val (name, f) = withContext(Dispatchers.IO) {
                    val n = store.displayName(uri) ?: "tep"
                    val tmp = File(app.cacheDir, "ocr_src." + n.substringAfterLast('.', "bin"))
                    app.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                    n to tmp
                }
                try {
                    Extractor.analyze(f, name, data.types, data.issuers())
                } finally {
                    f.delete()
                }
            }
            ocrBusy = false
            onDone(res)
        }
    }

    /** Đọc lại file đã đính kèm của một văn bản. */
    fun analyzeExisting(doc: Doc, onDone: (Result<Analysis>) -> Unit) {
        viewModelScope.launch {
            ocrBusy = true
            val res = runCatching {
                val name = doc.fileName ?: error("Văn bản chưa có file đính kèm.")
                val f = store.attachFile(doc.id, name)
                if (!f.exists()) error("Không tìm thấy file đính kèm.")
                Extractor.analyze(f, name, data.types, data.issuers())
            }
            ocrBusy = false
            onDone(res)
        }
    }

    // ---- sao lưu / khôi phục ----

    fun exportBackup(uri: Uri, zip: Boolean) {
        viewModelScope.launch {
            busy = true
            val snapshot = data
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri)!!.use { out ->
                        if (zip) store.exportZip(snapshot, out) else store.exportJson(snapshot, out)
                    }
                }.isSuccess
            }
            busy = false
            if (ok) {
                val now = System.currentTimeMillis()
                lastBackupMs = now
                backupReminderDismissed = false
                saver.execute { runCatching { store.writeLastBackupEpochMs(now) } }
            }
            infoDialog = if (ok) "Đã sao lưu ${snapshot.docs.size} văn bản + ${snapshot.trash.size} trong thùng rác." else "Sao lưu thất bại."
        }
    }

    fun importBackup(uri: Uri, mode: ImportMode) {
        viewModelScope.launch {
            busy = true
            val cur = data
            val res = withContext(Dispatchers.IO) { runCatching { store.import(cur, uri, mode) } }
            busy = false
            res.onSuccess { r ->
                commit(r.data)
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
