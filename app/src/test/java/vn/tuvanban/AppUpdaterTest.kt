package vn.tuvanban

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Test các hàm thuần của AppUpdater (không cần Context/Android). */
class AppUpdaterTest {

    @Test
    fun parseSemver() {
        assertEquals(listOf(1, 0, 0), AppUpdater.parseSemver("v1.0.0"))
        assertEquals(listOf(1, 0, 0), AppUpdater.parseSemver("V1.0.0"))
        assertEquals(listOf(1, 2, 3), AppUpdater.parseSemver("1.2.3"))
        assertEquals(listOf(1, 2, 0), AppUpdater.parseSemver("1.2"))
        assertEquals(listOf(1, 0, 0), AppUpdater.parseSemver("1.0.0-beta"))
        assertEquals(listOf(1, 0, 0), AppUpdater.parseSemver("1.0.0+build"))
        assertNull(AppUpdater.parseSemver("abc"))
        assertNull(AppUpdater.parseSemver("1.2.3.4"))
        assertNull(AppUpdater.parseSemver("1.x.0"))
        assertNull(AppUpdater.parseSemver(""))
        assertNull(AppUpdater.parseSemver(null))
    }

    @Test
    fun compareSemver() {
        assertTrue(AppUpdater.compareSemver("v1.0.1", "1.0.0") > 0)
        assertTrue(AppUpdater.compareSemver("1.0.0", "v1.0.1") < 0)
        assertTrue(AppUpdater.compareSemver("v1.1.0", "1.0.0") > 0)
        assertEquals(0, AppUpdater.compareSemver("v1.0.0", "1.0.0"))
        assertEquals(0, AppUpdater.compareSemver("1.2", "1.2.0"))
        // Tag v1.0.0 mới hơn bản đang cài 1.0.0 thì không — đúng cho đợt
        // release đầu tiên có nút cập nhật (bản 1.0.0 cài tay trước).
        assertEquals(0, AppUpdater.compareSemver("v1.0.0", "1.0.0"))
    }

    @Test
    fun allowedApkUrl() {
        assertTrue(
            AppUpdater.isAllowedApkUrl(
                "https://github.com/MarcusBui/TuVanBan-Android/releases/download/v1.0.0/app-release.apk",
            ),
        )
        assertTrue(
            AppUpdater.isAllowedApkUrl(
                "https://objects.githubusercontent.com/MarcusBui/TuVanBan-Android/releases/download/v1.0.0/app-release.apk",
            ),
        )
        // Repo khác — không cho.
        assertFalse(
            AppUpdater.isAllowedApkUrl(
                "https://github.com/MarcusBui/quan-ly-ho-so-app/releases/download/v1.4.0/app-release.apk",
            ),
        )
        // Không phải https — không cho.
        assertFalse(
            AppUpdater.isAllowedApkUrl(
                "http://github.com/MarcusBui/TuVanBan-Android/releases/download/v1.0.0/app-release.apk",
            ),
        )
        // Host lạ — không cho.
        assertFalse(AppUpdater.isAllowedApkUrl("https://example.com/app-release.apk"))
        assertFalse(AppUpdater.isAllowedApkUrl(null))
        assertFalse(AppUpdater.isAllowedApkUrl(""))
    }
}
