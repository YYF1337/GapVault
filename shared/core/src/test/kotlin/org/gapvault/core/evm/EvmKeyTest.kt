package org.gapvault.core.evm

import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EvmKeyTest {

    private val privateKeyOne =
        "0000000000000000000000000000000000000000000000000000000000000001"

    @Test
    fun `私钥一地址向量`() {
        assertEquals(
            "0x7e5f4552091a69125d5dfcb7b8c2659029395bdf",
            EvmKey.addressOf(hexBytes(privateKeyOne))
        )
    }

    @Test
    fun `Hardhat 助记词派生首个地址`() {
        val mnemonic = "test test test test test test test test test test test junk"
        EvmKey.fromMnemonic(mnemonic).use { key ->
            assertEquals("0xf39fd6e51aad88f6f4ce6ab8827279cfffb92266", key.address())
            assertEquals(EvmKey.DEFAULT_PATH, key.derivationPath)
        }
    }

    @Test
    fun `EIP-155 官方示例交易`() {
        EvmKey.fromPrivateKey(hexBytes("46".repeat(32))).use { key ->
            val signed = key.signLegacyTransaction(
                nonce = BigInteger.valueOf(9),
                gasPrice = BigInteger.valueOf(20_000_000_000L),
                gasLimit = BigInteger.valueOf(21_000),
                to = "0x3535353535353535353535353535353535353535",
                value = BigInteger.TEN.pow(18),
                data = ByteArray(0),
                chainId = BigInteger.ONE
            )
            assertEquals(
                "0xf86c098504a817c800825208943535353535353535353535353535353535353535" +
                    "880de0b6b3a76400008025a028ef61340bd939bc2195fe537567866003e1a15d3c71ff63" +
                    "e1590620aa636276a067cbe9d8997f761aecb703304b3800ccf555c9f3dc64214b297f" +
                    "b1966a3b6d83",
                signed
            )
        }
    }

    @Test
    fun `EIP-1559 签名结构可恢复发送方`() {
        val chainId = BigInteger.ONE
        val nonce = BigInteger.ZERO
        val maxPriority = BigInteger.valueOf(1_000_000_000L)
        val maxFee = BigInteger.valueOf(2_000_000_000L)
        val gasLimit = BigInteger.valueOf(21_000)
        val to = "0x3535353535353535353535353535353535353535"
        val value = BigInteger.TEN.pow(18)

        EvmKey.fromPrivateKey(hexBytes("46".repeat(32))).use { key ->
            val signed = key.signEip1559Transaction(
                chainId = chainId,
                nonce = nonce,
                maxPriorityFeePerGas = maxPriority,
                maxFeePerGas = maxFee,
                gasLimit = gasLimit,
                to = to,
                value = value
            )
            assertTrue(signed.startsWith("0x02"), signed.take(8))

            val items = rlpListItems(hexBytes(signed.removePrefix("0x02")))
            assertEquals(12, items.size)
            assertEquals(chainId, BigInteger(1, items[0]))
            assertEquals(nonce, BigInteger(1, items[1]))
            assertEquals(maxPriority, BigInteger(1, items[2]))
            assertEquals(maxFee, BigInteger(1, items[3]))
            assertEquals(gasLimit, BigInteger(1, items[4]))
            assertEquals(to, "0x" + hex(items[5]))
            assertEquals(value, BigInteger(1, items[6]))
            assertEquals(0, items[7].size)
            assertEquals(0, items[8].size)
            assertTrue(items[9].isEmpty() || BigInteger(1, items[9]) == BigInteger.ZERO)

            val unsigned = Rlp.encode(
                Rlp.list(
                    Rlp.uint(chainId),
                    Rlp.uint(nonce),
                    Rlp.uint(maxPriority),
                    Rlp.uint(maxFee),
                    Rlp.uint(gasLimit),
                    Rlp.bytes(hexBytes(to)),
                    Rlp.uint(value),
                    Rlp.bytes(ByteArray(0)),
                    Rlp.list(emptyList())
                )
            )
            val digest = Keccak.keccak256(byteArrayOf(0x02), unsigned)
            val parity = if (items[9].isEmpty()) 0 else items[9].last().toInt() and 0xff
            assertTrue(parity in 0..1)
            val signature = items[10] + items[11] + byteArrayOf((27 + parity).toByte())
            assertEquals(key.address(), EvmKey.recoverAddress(digest, signature))
        }
    }

    @Test
    fun `personal_sign 确定性与地址恢复`() {
        EvmKey.fromPrivateKey(hexBytes(privateKeyOne)).use { key ->
            val message = "Hello".toByteArray()
            val first = key.personalSign(message)
            val second = key.personalSign(message)
            assertEquals(65, first.size)
            assertTrue(first.contentEquals(second))
            assertTrue((first[64].toInt() and 0xff) in 27..28)

            val prefix = "\u0019Ethereum Signed Message:\n${message.size}".toByteArray()
            val digest = Keccak.keccak256(prefix + message)
            assertEquals(key.address(), EvmKey.recoverAddress(digest, first))
        }
    }

    @Test
    fun `TRON 消息签名可恢复并区别于 EVM`() {
        EvmKey.fromPrivateKey(hexBytes(privateKeyOne)).use { key ->
            val message = "Hello TRON".toByteArray()
            val signature = key.tronMessageSign(message)
            assertEquals(65, signature.size)
            assertTrue((signature[64].toInt() and 0xff) in 27..28)
            val prefix = "\u0019TRON Signed Message:\n${message.size}".toByteArray()
            val digest = Keccak.keccak256(prefix + message)
            assertEquals(key.address(), EvmKey.recoverAddress(digest, signature))
            assertTrue(!signature.contentEquals(key.personalSign(message)))
        }
    }

    @Test
    fun `签名结果符合 low-s`() {
        EvmKey.fromPrivateKey(hexBytes(privateKeyOne)).use { key ->
            val signature = key.signDigest(Keccak.keccak256("gapvault".toByteArray()))
            val s = BigInteger(1, signature.copyOfRange(32, 64))
            assertTrue(s <= Secp256k1.halfN, hex(signature.copyOfRange(32, 64)))
        }
    }

    @Test
    fun `构造时复制私钥且清零后拒绝签名`() {
        val raw = hexBytes(privateKeyOne)
        val key = EvmKey.fromPrivateKey(raw)
        raw.fill(0)
        assertEquals("0x7e5f4552091a69125d5dfcb7b8c2659029395bdf", key.address())

        key.zeroize()
        assertFailsWith<IllegalStateException> {
            key.signDigest(Keccak.keccak256("data".toByteArray()))
        }
        assertFailsWith<IllegalArgumentException> { key.address() }
    }

    @Test
    fun `拒绝越界私钥`() {
        assertFailsWith<IllegalArgumentException> {
            EvmKey.fromPrivateKey(ByteArray(32))
        }
        assertFailsWith<IllegalArgumentException> {
            EvmKey.fromPrivateKey(hexBytes("ff".repeat(32)))
        }
    }

    private fun rlpListItems(data: ByteArray): List<ByteArray> {
        val top = decodeItem(data, 0)
        require(top.isList) { "顶层不是 RLP 列表" }
        val items = mutableListOf<ByteArray>()
        var offset = 0
        while (offset < top.payload.size) {
            val item = decodeItem(top.payload, offset)
            items += item.payload
            offset = item.next
        }
        return items
    }

    private fun decodeItem(data: ByteArray, offset: Int): DecodedItem {
        val first = data[offset].toInt() and 0xff
        return when {
            first < 0x80 -> DecodedItem(data.copyOfRange(offset, offset + 1), false, offset + 1)
            first <= 0xb7 -> {
                val length = first - 0x80
                DecodedItem(data.copyOfRange(offset + 1, offset + 1 + length), false, offset + 1 + length)
            }
            first <= 0xbf -> {
                val lengthOfLength = first - 0xb7
                val length = readLength(data, offset + 1, lengthOfLength)
                val start = offset + 1 + lengthOfLength
                DecodedItem(data.copyOfRange(start, start + length), false, start + length)
            }
            first <= 0xf7 -> {
                val length = first - 0xc0
                DecodedItem(data.copyOfRange(offset + 1, offset + 1 + length), true, offset + 1 + length)
            }
            else -> {
                val lengthOfLength = first - 0xf7
                val length = readLength(data, offset + 1, lengthOfLength)
                val start = offset + 1 + lengthOfLength
                DecodedItem(data.copyOfRange(start, start + length), true, start + length)
            }
        }
    }

    private fun readLength(data: ByteArray, offset: Int, size: Int): Int {
        var value = 0
        repeat(size) { value = (value shl 8) or (data[offset + it].toInt() and 0xff) }
        return value
    }

    private class DecodedItem(val payload: ByteArray, val isList: Boolean, val next: Int)

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun hexBytes(value: String): ByteArray {
        val text = value.removePrefix("0x").removePrefix("0X")
        return ByteArray(text.length / 2) { index ->
            text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
