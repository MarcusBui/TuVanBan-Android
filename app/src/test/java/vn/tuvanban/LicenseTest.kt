package vn.tuvanban

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenseTest {
    @Test
    fun machineTagAndCodeFormat() {
        val tag = License.machineTag("android-device-123")
        assertEquals(5, tag.size)
        val code = License.machineCode(tag)
        assertEquals(11, code.length)
        assertEquals('-', code[5])
    }

    @Test
    fun invalidPrefixFails() {
        val tag = License.machineTag("test")
        val res = License.verify("INVALID-KEY", tag)
        assertTrue(res is License.Result.Fail)
    }

    @Test
    fun invalidLengthFails() {
        val tag = License.machineTag("test")
        val res = License.verify("TVB1-AAAA-BBBB", tag)
        assertTrue(res is License.Result.Fail)
    }
}
