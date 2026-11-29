package vn.tuvanban

import android.content.Context
import androidx.room.withTransaction
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Kho dữ liệu Room + migration từ data.json cũ.
 *
 * Migration (chỉ chạy 1 lần):
 * - Nếu Room đã có văn bản thì không migrate lại.
 * - Nếu Room trống mà data.json còn dữ liệu thì đọc bằng [Store.load] cũ,
 *   insert toàn bộ trong 1 transaction, rồi đánh dấu đã migrate trong
 *   SharedPreferences. File data.json và data.json.bak được GIỮ LẠI làm
 *   bản dự phòng, không bao giờ xóa trong bước này.
 * - File đính kèm không di chuyển: vẫn nằm trong thư mục files/ của Store.
 */
class DocRepository(private val context: Context, private val db: TvbDatabase) {
    private val dao get() = db.docDao()
    private val store = Store(context)
    private val prefs = context.getSharedPreferences("tvb_room", Context.MODE_PRIVATE)

    val isMigrated: Boolean get() = prefs.getBoolean("migrated_v1", false)

    suspend fun migrateIfNeeded() = withContext(Dispatchers.IO) {
        if (isMigrated) return@withContext
        if (dao.docCount() > 0) {
            markMigrated()
            return@withContext
        }
        val legacy = runCatching { store.load() }.getOrNull() ?: Data()
        val data = legacy.syncCategories()
        db.withTransaction {
            dao.upsertDocs(data.docs.map { it.toEntity(isTrash = false) })
            dao.upsertDocs(data.trash.map { it.toEntity(isTrash = true) })
            dao.insertRelations(data.relations.map { it.toEntity() })
            dao.insertCategories(data.types.map { CategoryEntity("type", it) })
            dao.insertCategories(data.fields.map { CategoryEntity("field", it) })
        }
        markMigrated()
    }

    private fun markMigrated() {
        prefs.edit().putBoolean("migrated_v1", true).apply()
    }

    // ---- danh sách (paging) ----

    fun pagedDocs(
        tab: Int,
        type: String,
        field: String,
        issuer: String,
        year: String,
        kw: String,
        sort: SortOrder,
    ): Flow<PagingData<Doc>> {
        // PagingSource phải tạo mới mỗi lần factory được gọi (sau khi invalidate);
        // không được giữ 1 instance dùng lại.
        return Pager(
            config = PagingConfig(pageSize = 50, prefetchDistance = 10, enablePlaceholders = false),
            pagingSourceFactory = {
                when (sort) {
                    SortOrder.UPDATED_DESC -> dao.pagingUpdatedDesc(tab, type, field, issuer, year, kw)
                    SortOrder.DATE_DESC -> dao.pagingDateDesc(tab, type, field, issuer, year, kw)
                    SortOrder.DATE_ASC -> dao.pagingDateAsc(tab, type, field, issuer, year, kw)
                    SortOrder.CODE_ASC -> dao.pagingCodeAsc(tab, type, field, issuer, year, kw)
                    SortOrder.TITLE_ASC -> dao.pagingTitleAsc(tab, type, field, issuer, year, kw)
                }
            },
        ).flow.map { pagingData -> pagingData.map { it.toDoc() } }
    }

    // ---- luồng nhỏ ----
    fun docFlow(id: String): Flow<Doc?> = dao.docFlow(id).map { it?.toDoc() }
    suspend fun getDoc(id: String): Doc? = dao.getDoc(id)?.toDoc()
    fun trashFlow(): Flow<List<Doc>> = dao.trashFlow().map { list -> list.map { it.toDoc() } }
    fun docCountFlow(): Flow<Int> = dao.docCountFlow()
    fun trashCountFlow(): Flow<Int> = dao.trashCountFlow()
    fun issuersFlow(): Flow<List<String>> = dao.issuersFlow()
    fun yearsFlow(): Flow<List<String>> = dao.yearsFlow()
    fun typesFlow(): Flow<List<String>> = dao.categoriesFlow("type")
    fun fieldsFlow(): Flow<List<String>> = dao.categoriesFlow("field")
    fun relationsFlow(): Flow<List<Relation>> = dao.relationsFlow().map { list -> list.map { it.toRelation() } }
    fun typeUsageFlow(): Flow<Map<String, Int>> = dao.typeUsageFlow().map { rows -> rows.associate { it.key to it.cnt } }
    fun fieldUsageFlow(): Flow<Map<String, Int>> = dao.fieldUsageFlow().map { rows -> rows.associate { it.key to it.cnt } }

    suspend fun searchCandidates(excludeId: String, kw: String, limit: Int = 15): List<Doc> =
        dao.searchCandidates(excludeId, kw, limit).map { it.toDoc() }

    suspend fun findDuplicate(code: String, exceptId: String?): Doc? {
        val c = code.trim()
        if (c.isEmpty()) return null
        return dao.findDuplicate(c, exceptId ?: "")?.toDoc()
    }

    // ---- ghi ----
    suspend fun upsertDoc(doc: Doc, isTrash: Boolean = false) {
        dao.upsertDoc(doc.toEntity(isTrash))
        ensureCategories(doc)
    }

    /** Thêm loại/lĩnh vực của văn bản vào danh mục nếu chưa có. */
    private suspend fun ensureCategories(doc: Doc) {
        if (doc.type.isNotEmpty()) dao.insertCategory(CategoryEntity("type", doc.type))
        if (doc.field.isNotEmpty()) dao.insertCategory(CategoryEntity("field", doc.field))
    }

    suspend fun toggleStarred(id: String) {
        val cur = dao.getDoc(id) ?: return
        dao.setStarred(id, !cur.starred)
    }

    suspend fun toggleFrequent(id: String) {
        val cur = dao.getDoc(id) ?: return
        dao.setFrequent(id, !cur.frequent)
    }

    suspend fun moveToTrash(id: String) {
        dao.moveToTrash(id, nowIso())
    }

    /**
     * Khôi phục từ thùng rác. Nếu id đã có văn bản đang dùng thì cấp id mới,
     * copy file đính kèm sang id mới và cập nhật lại các liên kết trỏ tới id cũ.
     */
    suspend fun restoreFromTrash(id: String): Boolean = withContext(Dispatchers.IO) {
        val trashed = dao.getDoc(id) ?: return@withContext false
        if (trashed.isTrash != 1) return@withContext false
        var restored = trashed.toDoc().copy(deletedAt = null)
        val clash = dao.getDoc(id)?.takeIf { it.isTrash == 0 }
        if (clash != null) {
            val newId = newId("doc")
            store.readAttachment(restored)?.let { store.saveAttachmentBytes(newId, it.name, it.bytes) }
            restored = restored.copy(id = newId)
            db.withTransaction {
                dao.deleteDoc(id)
                dao.upsertDoc(restored.toEntity(isTrash = false))
                dao.remapRelationFrom(id, newId)
                dao.remapRelationTo(id, newId)
            }
        } else {
            dao.restoreFromTrash(id)
        }
        true
    }

    suspend fun purgeDoc(id: String) {
        withContext(Dispatchers.IO) { store.deleteAttachment(id) }
        dao.deleteDoc(id)
    }

    suspend fun emptyTrash() {
        val trash = dao.getTrash()
        withContext(Dispatchers.IO) { trash.forEach { store.deleteAttachment(it.id) } }
        dao.deleteTrash()
    }

    // ---- danh mục ----
    suspend fun addCategory(isType: Boolean, name: String): Boolean {
        val kind = if (isType) "type" else "field"
        val existing = dao.getCategories(kind)
        if (existing.any { it.equals(name, ignoreCase = true) }) return false
        dao.insertCategory(CategoryEntity(kind, name))
        return true
    }

    suspend fun renameCategory(isType: Boolean, old: String, new: String): Boolean {
        val kind = if (isType) "type" else "field"
        val existing = dao.getCategories(kind)
        if (existing.any { it.equals(new, ignoreCase = true) }) return false
        db.withTransaction {
            dao.renameCategory(kind, old, new)
            if (isType) dao.renameTypeInDocs(old, new) else dao.renameFieldInDocs(old, new)
        }
        return true
    }

    suspend fun deleteCategory(isType: Boolean, name: String) {
        val kind = if (isType) "type" else "field"
        db.withTransaction {
            dao.deleteCategory(kind, name)
            if (isType) dao.clearTypeInDocs(name) else dao.clearFieldInDocs(name)
        }
    }

    // ---- liên kết ----
    suspend fun addRelation(from: String, to: String, type: String): Boolean {
        if (from == to) return false
        if (dao.relationExists(from, to, type) > 0) return false
        dao.insertRelation(Relation(newId("rel"), from, to, type, nowIso()).toEntity())
        return true
    }

    suspend fun removeRelation(id: String) {
        dao.deleteRelation(id)
    }

    // ---- snapshot cho sao lưu / khôi phục (định dạng cũ giữ nguyên) ----
    suspend fun snapshot(): Data = withContext(Dispatchers.IO) {
        val docs = dao.getAllActive().map { it.toDoc() }
        val trash = dao.getTrash().map { it.toDoc() }
        val types = dao.getCategories("type").ifEmpty { DEFAULT_TYPES }
        val fields = dao.getCategories("field").ifEmpty { DEFAULT_FIELDS }
        val relations = dao.getRelations().map { it.toRelation() }
        Data(docs, trash, types, fields, relations).syncCategories()
    }

    /** Thay toàn bộ DB bằng dữ liệu đã nhập (dùng cho cả Gộp và Ghi đè — ImportResult.data đã là dữ liệu hợp nhất). */
    suspend fun replaceAll(data: Data) {
        val d = data.syncCategories()
        db.withTransaction {
            dao.deleteAllDocs()
            dao.deleteAllRelations()
            dao.deleteAllCategories()
            dao.upsertDocs(d.docs.map { it.toEntity(isTrash = false) })
            dao.upsertDocs(d.trash.map { it.toEntity(isTrash = true) })
            dao.insertRelations(d.relations.map { it.toEntity() })
            dao.insertCategories(d.types.map { CategoryEntity("type", it) })
            dao.insertCategories(d.fields.map { CategoryEntity("field", it) })
        }
    }
}
