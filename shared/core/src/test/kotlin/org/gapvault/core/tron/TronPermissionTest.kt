package org.gapvault.core.tron

import org.gapvault.core.chain.Hashes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TronPermissionTest {

    @Test
    fun `default bitmap allows transfer and contract calls but not permission update`() {
        val operations = TronPermission.DEFAULT_ACTIVE_OPERATIONS
        assertTrue(TronPermission.isValidOperations(operations))
        assertTrue(TronPermission.hasOperation(operations, 1))
        assertTrue(TronPermission.hasOperation(operations, 31))
        assertFalse(
            TronPermission.hasOperation(
                operations,
                TronPermission.PERMISSION_UPDATE_CONTRACT_TYPE
            )
        )
    }

    @Test
    fun `normalize keeps permission update bit`() {
        val withUpdate = setBit(TronPermission.DEFAULT_ACTIVE_OPERATIONS, 46)
        assertTrue(TronPermission.hasOperation(withUpdate, 46))

        val normalized = TronPermission.normalizeActiveOperations(withUpdate)
        assertTrue(TronPermission.hasOperation(normalized, 46))
        assertEquals(64, normalized.length)
    }

    @Test
    fun `invalid bitmap falls back to empty`() {
        assertEquals(
            TronPermission.EMPTY_OPERATIONS,
            TronPermission.normalizeActiveOperations("zz")
        )
        assertFalse(TronPermission.isValidOperations(""))
        assertEquals(0, TronPermission.allowedOperationCount(""))
        assertTrue(TronPermission.isAllOperations(""))
    }

    @Test
    fun `toggle on invalid bitmap grants only selected operation`() {
        val result = TronPermission.setOperation("zz", 1, true)
        assertTrue(TronPermission.hasOperation(result, 1))
        assertFalse(TronPermission.hasOperation(result, 54))
        assertEquals(
            TronPermission.EMPTY_OPERATIONS,
            TronPermission.setOperation("zz", 1, false)
        )
    }

    @Test
    fun `toggle operations and read labels`() {
        val base = TronPermission.DEFAULT_ACTIVE_OPERATIONS
        val enabled = TronPermission.setOperation(base, 54, true)
        assertTrue(TronPermission.hasOperation(enabled, 54))
        assertEquals(64, enabled.length)
        assertTrue(TronPermission.operationLabels(enabled).contains("TRX 质押（2.0）"))

        val disabled = TronPermission.setOperation(enabled, 54, false)
        assertFalse(TronPermission.hasOperation(disabled, 54))
        assertEquals(base, disabled)
        assertTrue(TronPermission.operationLabels(base).contains("TRX 转账"))
    }

    @Test
    fun `operation list matches tronlink count and order`() {
        assertEquals(34, TronPermission.COMMON_OPERATIONS.size)
        assertEquals(
            listOf(
                1, 54, 55, 59, 56, 57, 58, 11, 12,
                31, 30, 33, 45, 48,
                0, 46, 10,
                4, 13, 16, 17, 18, 5, 8, 49,
                2, 9, 6, 15, 14,
                44, 41, 42, 43
            ),
            TronPermission.COMMON_OPERATIONS.map { it.type }
        )
    }

    private fun setBit(hex: String, bit: Int): String {
        val bytes = Hashes.hexToBytes(hex)
        val index = bit / 8
        bytes[index] = (bytes[index].toInt() or (1 shl (bit % 8))).toByte()
        return Hashes.bytesToHex(bytes)
    }
}
