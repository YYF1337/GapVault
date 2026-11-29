package org.gapvault.core.evm

import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals

class Eip712Test {

    private val mailTypedData = """
        {
          "types": {
            "EIP712Domain": [
              {"name": "name", "type": "string"},
              {"name": "version", "type": "string"},
              {"name": "chainId", "type": "uint256"},
              {"name": "verifyingContract", "type": "address"}
            ],
            "Person": [
              {"name": "name", "type": "string"},
              {"name": "wallet", "type": "address"}
            ],
            "Mail": [
              {"name": "from", "type": "Person"},
              {"name": "to", "type": "Person"},
              {"name": "contents", "type": "string"}
            ]
          },
          "primaryType": "Mail",
          "domain": {
            "name": "Ether Mail",
            "version": "1",
            "chainId": 1,
            "verifyingContract": "0xCcCCccccCCCCcCCCCCCcCcCccCcCCCcCcccccccC"
          },
          "message": {
            "from": {
              "name": "Cow",
              "wallet": "0xCD2a3d9F938E13CD947Ec05AbC7FE734Df8DD826"
            },
            "to": {
              "name": "Bob",
              "wallet": "0xbBbBBBBbbBBBbbbBbbBbbbbBBbBbbbbBbBbbBBbB"
            },
            "contents": "Hello, Bob!"
          }
        }
    """.trimIndent()

    @Test
    fun `Mail 官方 domain 与 message 哈希`() {
        assertEquals(
            "f2cee375fa42b42143804025fc449deafd50cc031ca257e0b194a650a912090f",
            hex(Eip712.domainSeparator(mailTypedData))
        )
        assertEquals(
            "c52c0ee5d84264471806290a3f2c4cecfc5490626bf912d01f240d7a274b371e",
            hex(Eip712.messageHash(mailTypedData))
        )
    }

    @Test
    fun `Mail 官方摘要`() {
        assertEquals(
            "be609aee343fb3c4b28e1df9e632fca64fcfaede20f02e86244efddf30957bd2",
            hex(Eip712.digest(mailTypedData))
        )
    }

    @Test
    fun `EvmKey 委托 EIP712 摘要`() {
        EvmKey.fromPrivateKey(hexBytes("0000000000000000000000000000000000000000000000000000000000000001"))
            .use { key ->
                assertEquals(
                    "be609aee343fb3c4b28e1df9e632fca64fcfaede20f02e86244efddf30957bd2",
                    hex(key.eip712Digest(mailTypedData))
                )
            }
    }

    @Test
    fun `数组 bytes 布尔与有符号整数编码`() {
        val typedData = """
            {
              "types": {
                "EIP712Domain": [{"name": "name", "type": "string"}],
                "Batch": [
                  {"name": "items", "type": "Item[]"},
                  {"name": "blob", "type": "bytes"},
                  {"name": "note", "type": "string"},
                  {"name": "flag", "type": "bool"},
                  {"name": "delta", "type": "int256"},
                  {"name": "tag", "type": "bytes4"}
                ],
                "Item": [{"name": "value", "type": "uint256"}]
              },
              "primaryType": "Batch",
              "domain": {"name": "GV"},
              "message": {
                "items": [{"value": 1}, {"value": 2}],
                "blob": "0xdeadbeef",
                "note": "hi",
                "flag": true,
                "delta": -1,
                "tag": "0x01020304"
              }
            }
        """.trimIndent()

        val domainTypeHash = typeHash("EIP712Domain(string name)")
        val expectedDomain = Keccak.keccak256(domainTypeHash, Keccak.keccak256("GV".toByteArray()))

        val itemTypeHash = typeHash("Item(uint256 value)")
        val itemsHash = Keccak.keccak256(
            Keccak.keccak256(itemTypeHash, uintWord(1)),
            Keccak.keccak256(itemTypeHash, uintWord(2))
        )
        val batchTypeHash = typeHash(
            "Batch(Item[] items,bytes blob,string note,bool flag,int256 delta,bytes4 tag)" +
                "Item(uint256 value)"
        )
        val flagWord = ByteArray(32).also { it[31] = 1 }
        val deltaWord = ByteArray(32) { 0xff.toByte() }
        val tagWord = ByteArray(32).also { hexBytes("01020304").copyInto(it) }
        val expectedMessage = Keccak.keccak256(
            batchTypeHash,
            itemsHash,
            Keccak.keccak256(hexBytes("deadbeef")),
            Keccak.keccak256("hi".toByteArray()),
            flagWord,
            deltaWord,
            tagWord
        )
        val expectedDigest = Keccak.keccak256(
            byteArrayOf(0x19, 0x01),
            expectedDomain,
            expectedMessage
        )

        assertEquals(hex(expectedDomain), hex(Eip712.domainSeparator(typedData)))
        assertEquals(hex(expectedMessage), hex(Eip712.messageHash(typedData)))
        assertEquals(hex(expectedDigest), hex(Eip712.digest(typedData)))
    }

    private fun typeHash(type: String): ByteArray = Keccak.keccak256(type.toByteArray())

    private fun uintWord(value: Long): ByteArray {
        val raw = BigInteger.valueOf(value).toByteArray()
        return ByteArray(32).also { raw.copyInto(it, 32 - raw.size) }
    }

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun hexBytes(value: String): ByteArray =
        ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}
