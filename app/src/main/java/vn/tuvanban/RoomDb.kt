package vn.tuvanban

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Lưu trữ Room (SQLite) — thay cho file data.json đọc hết vào RAM.
 *
 * Thiết kế:
 * - Một bảng `docs` cho cả văn bản đang dùng và thùng rác, phân biệt bằng
 *   cột [DocEntity.isTrash] (0 = đang dùng, 1 = thùng rác). Cách này giữ
 *   nguyên id / file đính kèm khi chuyển vào – ra thùng rác, và chỉ cần
 *   một DAO / một PagingSource cho danh sách chính.
 * - `searchText` là haystack đã foldVi (không dấu, chữ thường) của
 *   tiêu đề / số / cơ quan / người ký / chức vụ / ghi chú, để tìm kiếm
 *   chạy bằng SQL LIKE thay vì lọc hết trong RAM.
 * - `codeLower` / `titleLower` đã foldVi để sắp xếp A–Z không phân biệt dấu.
 * - File đính kèm KHÔNG đưa vào DB, vẫn nằm trong thư mục files/ của
 *   Store.kt; DB chỉ giữ metadata (hasFile / fileName / fileType).
 * - Định dạng sao lưu JSON/ZIP (tvb-json v2 / tvb-zip v1) giữ nguyên để
 *   tương thích bản máy tính; xuất/nhập chuyển đổi qua lại với [Doc].
 */
@Entity(
    tableName = "docs",
    indices = [
        Index("code"),
        Index("date"),
        Index("type"),
        Index("field"),
        Index("issuer"),
        Index("updatedAt"),
    ],
)
data class DocEntity(
    @PrimaryKey val id: String,
    val code: String,
    val codeLower: String,
    val title: String,
    val titleLower: String,
    val type: String,
    val field: String,
    val issuer: String,
    val signer: String,
    val position: String,
    val date: String, // ISO yyyy-MM-dd hoặc rỗng
    val note: String,
    val starred: Boolean,
    val frequent: Boolean,
    val hasFile: Boolean,
    val fileName: String?,
    val fileType: String?,
    val updatedAt: String,
    val deletedAt: String?,
    val isTrash: Int, // 0 = đang dùng, 1 = thùng rác
    val searchText: String,
)

@Entity(tableName = "relations", indices = [Index("fromId"), Index("toId")])
data class RelationEntity(
    @PrimaryKey val id: String,
    val fromId: String,
    val toId: String,
    val type: String,
    val createdAt: String,
)

@Entity(tableName = "categories", primaryKeys = ["kind", "name"])
data class CategoryEntity(
    val kind: String, // "type" hoặc "field"
    val name: String,
)

data class CountRow(val key: String, val cnt: Int)

fun Doc.toEntity(isTrash: Boolean = false): DocEntity = DocEntity(
    id = id,
    code = code,
    codeLower = foldVi(code),
    title = title,
    titleLower = foldVi(title),
    type = type,
    field = field,
    issuer = issuer,
    signer = signer,
    position = position,
    date = date,
    note = note,
    starred = starred,
    frequent = frequent,
    hasFile = hasFile,
    fileName = fileName,
    fileType = fileType,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    isTrash = if (isTrash) 1 else 0,
    searchText = haystack(this),
)

fun DocEntity.toDoc(): Doc = Doc(
    id = id,
    code = code,
    title = title,
    type = type,
    field = field,
    issuer = issuer,
    signer = signer,
    position = position,
    date = date,
    note = note,
    starred = starred,
    frequent = frequent,
    hasFile = hasFile,
    fileName = fileName,
    fileType = fileType,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun Relation.toEntity(): RelationEntity =
    RelationEntity(id = id, fromId = from, toId = to, type = type, createdAt = createdAt)

fun RelationEntity.toRelation(): Relation =
    Relation(id = id, from = fromId, to = toId, type = type, createdAt = createdAt)

@Dao
interface DocDao {
    // ---- danh sách chính (paging, 50/trang) ----
    // Điều kiện lọc dùng chung cho cả 5 cách sắp xếp; Room không cho ORDER BY
    // động theo tham số một cách an toàn nên mỗi cách sắp xếp có 1 query riêng.
    @Query(
        """SELECT * FROM docs WHERE isTrash = 0
        AND (:tab <> 1 OR starred = 1) AND (:tab <> 2 OR frequent = 1)
        AND (:type = '' OR type = :type)
        AND (:field = '' OR field = :field)
        AND (:issuer = '' OR issuer = :issuer)
        AND (:year = '' OR substr(date, 1, 4) = :year)
        AND (:kw = '' OR searchText LIKE '%' || :kw || '%')
        ORDER BY updatedAt DESC, id DESC""",
    )
    fun pagingUpdatedDesc(tab: Int, type: String, field: String, issuer: String, year: String, kw: String): PagingSource<Int, DocEntity>

    @Query(
        """SELECT * FROM docs WHERE isTrash = 0
        AND (:tab <> 1 OR starred = 1) AND (:tab <> 2 OR frequent = 1)
        AND (:type = '' OR type = :type)
        AND (:field = '' OR field = :field)
        AND (:issuer = '' OR issuer = :issuer)
        AND (:year = '' OR substr(date, 1, 4) = :year)
        AND (:kw = '' OR searchText LIKE '%' || :kw || '%')
        ORDER BY CASE WHEN date = '' THEN '0000-00-00' ELSE date END DESC, updatedAt DESC""",
    )
    fun pagingDateDesc(tab: Int, type: String, field: String, issuer: String, year: String, kw: String): PagingSource<Int, DocEntity>

    @Query(
        """SELECT * FROM docs WHERE isTrash = 0
        AND (:tab <> 1 OR starred = 1) AND (:tab <> 2 OR frequent = 1)
        AND (:type = '' OR type = :type)
        AND (:field = '' OR field = :field)
        AND (:issuer = '' OR issuer = :issuer)
        AND (:year = '' OR substr(date, 1, 4) = :year)
        AND (:kw = '' OR searchText LIKE '%' || :kw || '%')
        ORDER BY CASE WHEN date = '' THEN '9999-99-99' ELSE date END ASC, updatedAt DESC""",
    )
    fun pagingDateAsc(tab: Int, type: String, field: String, issuer: String, year: String, kw: String): PagingSource<Int, DocEntity>

    @Query(
        """SELECT * FROM docs WHERE isTrash = 0
        AND (:tab <> 1 OR starred = 1) AND (:tab <> 2 OR frequent = 1)
        AND (:type = '' OR type = :type)
        AND (:field = '' OR field = :field)
        AND (:issuer = '' OR issuer = :issuer)
        AND (:year = '' OR substr(date, 1, 4) = :year)
        AND (:kw = '' OR searchText LIKE '%' || :kw || '%')
        ORDER BY codeLower ASC, updatedAt DESC""",
    )
    fun pagingCodeAsc(tab: Int, type: String, field: String, issuer: String, year: String, kw: String): PagingSource<Int, DocEntity>

    @Query(
        """SELECT * FROM docs WHERE isTrash = 0
        AND (:tab <> 1 OR starred = 1) AND (:tab <> 2 OR frequent = 1)
        AND (:type = '' OR type = :type)
        AND (:field = '' OR field = :field)
        AND (:issuer = '' OR issuer = :issuer)
        AND (:year = '' OR substr(date, 1, 4) = :year)
        AND (:kw = '' OR searchText LIKE '%' || :kw || '%')
        ORDER BY titleLower ASC, updatedAt DESC""",
    )
    fun pagingTitleAsc(tab: Int, type: String, field: String, issuer: String, year: String, kw: String): PagingSource<Int, DocEntity>

    // ---- truy vấn đơn ----
    @Query("SELECT * FROM docs WHERE id = :id LIMIT 1")
    fun docFlow(id: String): Flow<DocEntity?>

    @Query("SELECT * FROM docs WHERE id = :id LIMIT 1")
    suspend fun getDoc(id: String): DocEntity?

    @Query("SELECT * FROM docs WHERE isTrash = 0 ORDER BY updatedAt DESC")
    suspend fun getAllActive(): List<DocEntity>

    @Query("SELECT * FROM docs WHERE isTrash = 1 ORDER BY deletedAt DESC")
    fun trashFlow(): Flow<List<DocEntity>>

    @Query("SELECT * FROM docs WHERE isTrash = 1 ORDER BY deletedAt DESC")
    suspend fun getTrash(): List<DocEntity>

    @Query("SELECT COUNT(*) FROM docs WHERE isTrash = 0")
    fun docCountFlow(): Flow<Int>

    @Query("SELECT COUNT(*) FROM docs WHERE isTrash = 1")
    fun trashCountFlow(): Flow<Int>

    @Query("SELECT COUNT(*) FROM docs WHERE isTrash = 0")
    suspend fun docCount(): Int

    @Query("SELECT DISTINCT issuer FROM docs WHERE isTrash = 0 AND issuer <> '' ORDER BY LOWER(issuer)")
    fun issuersFlow(): Flow<List<String>>

    @Query("SELECT DISTINCT substr(date, 1, 4) FROM docs WHERE isTrash = 0 AND length(date) >= 4 ORDER BY 1 DESC")
    fun yearsFlow(): Flow<List<String>>

    @Query("SELECT * FROM docs WHERE isTrash = 0 AND id <> :excludeId AND (:kw = '' OR searchText LIKE '%' || :kw || '%') ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun searchCandidates(excludeId: String, kw: String, limit: Int): List<DocEntity>

    @Query("SELECT * FROM docs WHERE isTrash = 0 AND LOWER(TRIM(code)) = LOWER(TRIM(:code)) AND id <> :exceptId LIMIT 1")
    suspend fun findDuplicate(code: String, exceptId: String): DocEntity?

    @Query("SELECT type AS \"key\", COUNT(*) AS cnt FROM docs WHERE isTrash = 0 GROUP BY type")
    fun typeUsageFlow(): Flow<List<CountRow>>

    @Query("SELECT field AS \"key\", COUNT(*) AS cnt FROM docs WHERE isTrash = 0 GROUP BY field")
    fun fieldUsageFlow(): Flow<List<CountRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDoc(doc: DocEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocs(docs: List<DocEntity>)

    @Update
    suspend fun updateDoc(doc: DocEntity)

    @Query("UPDATE docs SET starred = :starred WHERE id = :id")
    suspend fun setStarred(id: String, starred: Boolean)

    @Query("UPDATE docs SET frequent = :frequent WHERE id = :id")
    suspend fun setFrequent(id: String, frequent: Boolean)

    @Query("UPDATE docs SET isTrash = 1, deletedAt = :deletedAt WHERE id = :id")
    suspend fun moveToTrash(id: String, deletedAt: String)

    @Query("UPDATE docs SET isTrash = 0, deletedAt = NULL WHERE id = :id")
    suspend fun restoreFromTrash(id: String)

    @Query("DELETE FROM docs WHERE id = :id")
    suspend fun deleteDoc(id: String)

    @Query("DELETE FROM docs WHERE isTrash = 1")
    suspend fun deleteTrash()

    @Query("DELETE FROM docs")
    suspend fun deleteAllDocs()

    @Query("UPDATE docs SET type = :newName WHERE type = :old AND isTrash = 0")
    suspend fun renameTypeInDocs(old: String, newName: String)

    @Query("UPDATE docs SET field = :newName WHERE field = :old AND isTrash = 0")
    suspend fun renameFieldInDocs(old: String, newName: String)

    @Query("UPDATE docs SET type = '' WHERE type = :name AND isTrash = 0")
    suspend fun clearTypeInDocs(name: String)

    @Query("UPDATE docs SET field = '' WHERE field = :name AND isTrash = 0")
    suspend fun clearFieldInDocs(name: String)

    // ---- liên kết ----
    @Query("SELECT * FROM relations ORDER BY createdAt DESC")
    fun relationsFlow(): Flow<List<RelationEntity>>

    @Query("SELECT * FROM relations ORDER BY createdAt DESC")
    suspend fun getRelations(): List<RelationEntity>

    @Query("SELECT * FROM relations WHERE (fromId = :id OR toId = :id)")
    suspend fun relationsFor(id: String): List<RelationEntity>

    @Query("SELECT COUNT(*) FROM relations WHERE fromId = :from AND toId = :to AND type = :type")
    suspend fun relationExists(from: String, to: String, type: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRelation(rel: RelationEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRelations(rels: List<RelationEntity>)

    @Query("DELETE FROM relations WHERE id = :id")
    suspend fun deleteRelation(id: String)

    @Query("UPDATE relations SET fromId = :newId WHERE fromId = :oldId")
    suspend fun remapRelationFrom(oldId: String, newId: String)

    @Query("UPDATE relations SET toId = :newId WHERE toId = :oldId")
    suspend fun remapRelationTo(oldId: String, newId: String)

    @Query("DELETE FROM relations")
    suspend fun deleteAllRelations()

    // ---- danh mục ----
    @Query("SELECT name FROM categories WHERE kind = :kind ORDER BY name")
    fun categoriesFlow(kind: String): Flow<List<String>>

    @Query("SELECT name FROM categories WHERE kind = :kind ORDER BY name")
    suspend fun getCategories(kind: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategory(cat: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategories(cats: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE kind = :kind AND name = :name")
    suspend fun deleteCategory(kind: String, name: String)

    @Query("UPDATE categories SET name = :newName WHERE kind = :kind AND name = :old")
    suspend fun renameCategory(kind: String, old: String, newName: String)

    @Query("DELETE FROM categories")
    suspend fun deleteAllCategories()
}

@Database(
    entities = [DocEntity::class, RelationEntity::class, CategoryEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class TvbDatabase : RoomDatabase() {
    abstract fun docDao(): DocDao

    companion object {
        @Volatile
        private var INSTANCE: TvbDatabase? = null

        fun get(context: Context): TvbDatabase =
            INSTANCE ?: synchronized(TvbDatabase::class.java) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TvbDatabase::class.java,
                    "tvb.db",
                ).build().also { INSTANCE = it }
            }

        fun inMemory(context: Context): TvbDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, TvbDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
