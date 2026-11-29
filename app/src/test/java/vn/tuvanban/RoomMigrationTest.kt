package vn.tuvanban

import android.content.Context
import androidx.paging.PagingSource
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Kiểm thử Room + migration từ data.json cũ.
 * Chạy bằng Robolectric (JVM, không cần máy thật / emulator).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomMigrationTest {
    private lateinit var ctx: Context
    private lateinit var db: TvbDatabase
    private lateinit var repo: DocRepository

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        db = TvbDatabase.inMemory(ctx)
        repo = DocRepository(ctx, db)
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun sampleDoc(id: String, title: String, code: String = "1/2024/QD-UBND") =
        Doc(
            id = id, code = code, title = title, type = "Quyết định",
            field = "Hành chính", issuer = "Ủy ban nhân dân tỉnh",
            date = "2024-01-21", updatedAt = "2024-01-21T00:00:00Z",
        )

    @Test
    fun insertAndPagingLoad() = runTest {
        repo.upsertDoc(sampleDoc("doc_1", "Quyết định về việc giao đất"))
        repo.upsertDoc(sampleDoc("doc_2", "Công văn về việc thu hồi đất", "2/2024/CV-UBND"))
        val source = db.docDao().pagingUpdatedDesc(0, "", "", "", "", "")
        val result = source.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 50, placeholdersEnabled = false),
        )
        val page = result as PagingSource.LoadResult.Page
        assertEquals(2, page.data.size)
    }

    @Test
    fun searchIsDiacriticInsensitive() = runTest {
        repo.upsertDoc(sampleDoc("doc_1", "Quyết định về việc giao đất"))
        repo.upsertDoc(sampleDoc("doc_2", "Báo cáo tổng kết năm", "3/2024/BC-UBND"))
        // "quyet dinh" (không dấu) phải tìm được "Quyết định".
        val found = repo.searchCandidates("", "quyet dinh")
        assertEquals(1, found.size)
        assertEquals("doc_1", found.first().id)
    }

    @Test
    fun filterByTypeAndStarred() = runTest {
        repo.upsertDoc(sampleDoc("doc_1", "Quyết định A"))
        repo.upsertDoc(sampleDoc("doc_2", "Báo cáo B", "3/2024/BC-UBND").copy(type = "Báo cáo"))
        repo.toggleStarred("doc_1")
        val source = db.docDao().pagingUpdatedDesc(1, "Quyết định", "", "", "", "")
        val result = source.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 50, placeholdersEnabled = false),
        )
        val page = result as PagingSource.LoadResult.Page
        assertEquals(1, page.data.size)
        assertEquals("doc_1", page.data.first().id)
    }

    @Test
    fun migrateFromLegacyJsonKeepsDataAndFile() = runTest {
        val legacy = Data(
            docs = listOf(sampleDoc("doc_1", "Quyết định về việc giao đất")),
            trash = listOf(sampleDoc("doc_9", "Văn bản đã xóa", "9/2024/QD-UBND")),
            types = listOf("Quyết định"),
            fields = listOf("Hành chính"),
            relations = listOf(Relation("rel_1", "doc_1", "doc_9", "related", "2024-01-21T00:00:00Z")),
        )
        Store(ctx).save(legacy)
        assertTrue(File(ctx.filesDir, "data.json").exists())

        repo.migrateIfNeeded()

        assertEquals(1, db.docDao().docCount())
        assertEquals(1, db.docDao().getTrash().size)
        assertEquals(1, db.docDao().getRelations().size)
        assertEquals(listOf("Quyết định"), db.docDao().getCategories("type"))
        assertEquals("Quyết định về việc giao đất", repo.getDoc("doc_1")?.title)
        // Chạy lại không migrate lần 2 (không nhân đôi dữ liệu).
        repo.migrateIfNeeded()
        assertEquals(1, db.docDao().docCount())
        // File cũ được giữ lại làm bản dự phòng, không bị xóa.
        assertTrue(File(ctx.filesDir, "data.json").exists())
    }
}
