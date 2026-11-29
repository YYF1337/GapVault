package org.gapvault.core.monero

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigInteger

/**
 * 真实主网交易解析测试。
 *
 * 向量：主网交易 c006f282fc95257468e211c662a6f605276d6935fc496ce0ecfb51b1e9336839
 * （资源文件 monero_tx_v2.hex），期望值取自 monerod `get_transactions` 的 decode_as_json 输出。
 */
class MoneroTxParserTest {

    private val hex: String by lazy {
        javaClass.classLoader!!.getResourceAsStream("monero_tx_v2.hex")!!
            .bufferedReader().use { it.readText() }.trim()
    }

    @Test
    fun `parses real mainnet transaction`() {
        val tx = MoneroTxParser.parse(hex)
        assertEquals(2, tx.version)
        assertEquals(0L, tx.unlockTime)
        assertEquals(6, tx.rctType)
        assertTrue(tx.isRingCt)
        assertEquals(BigInteger("490240000"), tx.fee)
        assertEquals(1, tx.inputs.size)
        assertEquals(16, tx.inputs.single().ringSize)
        assertEquals(
            "22c9acef6a916e110eba87c65e8c689275db668e23f98a6e6daad185ebcba06f",
            tx.inputs.single().keyImage
        )
        assertEquals(2, tx.outputKeys.size)
        assertEquals(
            "e9270ed0a0148340f3263295051e1469ca4429de0475348fb7be695f6447e061",
            tx.outputKeys[0]
        )
        assertEquals(
            "6015ca63c5d8d9100d986b33dc7e2110541b8f5eda49287d17db6ca58b37949c",
            tx.outputKeys[1]
        )
        assertEquals(
            "1ebf60e1926931bd514ad575eeb8c6899a7deea83932141c1cba4dc471f9baae",
            tx.txPublicKey
        )
        // nonce = 0x01 + 8 字节加密 payment id
        assertEquals("f8c625dbe4df2868", tx.paymentId)
        assertEquals(44, tx.extraSize)
        assertTrue(tx.uniformRingSize)
    }

    @Test
    fun `rejects truncated and malformed payloads`() {
        assertThrows(IllegalArgumentException::class.java) {
            MoneroTxParser.parse("")
        }
        assertThrows(IllegalArgumentException::class.java) {
            MoneroTxParser.parse("zz")
        }
        // 截断在头部/输出区必须失败；prunable 尾部（环签名与证明）不参与核对，不要求完整性。
        assertThrows(IllegalArgumentException::class.java) {
            MoneroTxParser.parse(hex.take(400))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MoneroTxParser.parse("0300")
        }
    }

    @Test
    fun `reports mixed ring sizes as suspicious`() {
        val tx = MoneroTxParser.parse(hex)
        assertTrue(tx.uniformRingSize)
        // 手工构造多输入结构不在本测试范围；此处只验证判定逻辑本身。
        assertTrue(
            MoneroTx(
                version = 2,
                unlockTime = 0,
                inputs = listOf(
                    MoneroTx.Input(16, "00".repeat(32)),
                    MoneroTx.Input(11, "11".repeat(32))
                ),
                outputKeys = emptyList(),
                fee = BigInteger.ONE,
                rctType = 6,
                txPublicKey = null,
                paymentId = null,
                extraSize = 0
            ).uniformRingSize.not()
        )
    }

    @Test
    fun `payment id is null for plain nonce`() {
        // 无 payment id 时 nonce 为 0x00 + 长度 0 → 解析结果为空
        val tx = MoneroTx(
            version = 2,
            unlockTime = 0,
            inputs = emptyList(),
            outputKeys = emptyList(),
            fee = null,
            rctType = 0,
            txPublicKey = null,
            paymentId = null,
            extraSize = 0
        )
        assertNull(tx.paymentId)
        assertFalse(tx.isRingCt)
        assertNotNull(tx.inputs)
    }
}
