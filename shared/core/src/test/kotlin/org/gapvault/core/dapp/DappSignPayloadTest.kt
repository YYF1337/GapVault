package org.gapvault.core.dapp

import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.evm.EvmKey
import org.gapvault.core.evm.Secp256k1
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DappSignPayloadTest {

    private val address = "0x1111111111111111111111111111111111111111"

    @Test
    fun `parses legacy transaction fields`() {
        val raw = """
            {"method":"eth_sendTransaction","params":[{
              "from":"$address",
              "to":"0x2222222222222222222222222222222222222222",
              "value":"0x1",
              "nonce":"0x2",
              "gas":"0x5208",
              "gasPrice":"0x3b9aca00",
              "chainId":"0x1"
            }]}
        """.trimIndent()

        val payload = DappSignPayload.parse(raw) as DappSignPayload.EvmTransaction
        assertEquals(1L, payload.chainId)
        assertEquals(2L, payload.nonce.toLong())
        assertEquals(21000L, payload.gasLimit.toLong())
        assertEquals(1_000_000_000L, payload.gasPrice?.toLong())
        assertEquals("0x2222222222222222222222222222222222222222", payload.to)
        assertTrue(payload.data.isEmpty())
    }

    @Test
    fun `rejects transaction without nonce`() {
        val raw = """
            {"method":"eth_sendTransaction","params":[{
              "from":"$address","to":"0x2222222222222222222222222222222222222222",
              "gas":"0x5208","gasPrice":"0x1","chainId":1
            }]}
        """.trimIndent()
        assertFailsWith<DappDecodeException> { DappSignPayload.parse(raw) }
    }

    @Test
    fun `parses personal sign bytes and signs`() {
        val raw = """
            {"method":"personal_sign","params":["0x48656c6c6f","$address"]}
        """.trimIndent()
        val payload = DappSignPayload.parse(raw) as DappSignPayload.EvmMessage
        assertEquals("Hello", String(payload.message))
        assertEquals(address, payload.address)
    }

    @Test
    fun `rejects tron signing when raw data is malformed`() {
        val raw = """
            {"method":"tron_signTransaction","params":[{
              "transaction":{"txID":"aabb","raw_data_hex":"0a020102"}
            }]}
        """.trimIndent()
        assertFailsWith<DappDecodeException> { DappSignPayload.parse(raw) }
    }

    @Test
    fun `parses verified tron transfer`() {
        val owner = "41" + "11".repeat(20)
        val to = "41" + "22".repeat(20)
        val rawData = tronTransfer(owner, to, 1_000_000L)
        val rawHex = org.gapvault.core.chain.Hashes.bytesToHex(rawData)
        val txId = org.gapvault.core.chain.Hashes.bytesToHex(
            org.gapvault.core.chain.Hashes.sha256(rawData)
        )
        val display = """
            {
              "contract":[{
                "type":"TransferContract",
                "parameter":{"value":{
                  "owner_address":"$owner",
                  "to_address":"$to",
                  "amount":1000000
                }}
              }],
              "ref_block_bytes":"0012",
              "ref_block_num":100,
              "ref_block_hash":"0102030405060708",
              "expiration":1700000000000,
              "timestamp":1699999999000
            }
        """.trimIndent()
        val raw = com.google.gson.JsonObject().apply {
            addProperty("method", "tron_signTransaction")
            add(
                "params",
                com.google.gson.JsonArray().apply {
                    add(com.google.gson.JsonObject().apply {
                        add("raw_data", com.google.gson.JsonParser.parseString(display))
                        addProperty("raw_data_hex", rawHex)
                        addProperty("txID", txId)
                    })
                }
            )
            addProperty("chainId", "tron:mainnet")
        }.toString()

        val payload = DappSignPayload.parse(raw) as DappSignPayload.TronTransaction
        assertEquals(txId, payload.txId)
        assertTrue(payload.rawData.contentEquals(rawData))
        assertTrue(DappDecoder.decode(raw).canSign)
    }

    @Test
    fun `parses walletconnect tron transaction shape`() {
        val owner = "41" + "11".repeat(20)
        val to = "41" + "22".repeat(20)
        val rawData = tronTransfer(owner, to, 1_000_000L)
        val rawHex = org.gapvault.core.chain.Hashes.bytesToHex(rawData)
        val txId = org.gapvault.core.chain.Hashes.bytesToHex(
            org.gapvault.core.chain.Hashes.sha256(rawData)
        )
        val display = """
            {
              "contract":[{
                "type":"TransferContract",
                "parameter":{"value":{
                  "owner_address":"$owner",
                  "to_address":"$to",
                  "amount":1000000
                }}
              }],
              "ref_block_bytes":"0012",
              "ref_block_num":100,
              "ref_block_hash":"0102030405060708",
              "expiration":1700000000000,
              "timestamp":1699999999000
            }
        """.trimIndent()
        val raw = """
            {"method":"tron_signTransaction","params":{
              "address":"$owner",
              "transaction":{"transaction":{
                "raw_data":$display,
                "raw_data_hex":"$rawHex",
                "txID":"$txId"
              }}
            }}
        """.trimIndent()

        val payload = DappSignPayload.parse(raw) as DappSignPayload.TronTransaction
        assertEquals(txId, payload.txId)
        assertTrue(payload.rawData.contentEquals(rawData))
    }

    @Test
    fun `parses and decodes tron sign message`() {
        val owner = "41" + "11".repeat(20)
        val raw = """
            {"method":"tron_signMessage","params":{
              "address":"$owner",
              "message":"Hello TRON"
            }}
        """.trimIndent()

        val payload = DappSignPayload.parse(raw) as DappSignPayload.TronMessage
        assertEquals(owner, payload.address)
        assertEquals("Hello TRON", String(payload.message))
        val request = DappDecoder.decode(raw)
        assertTrue(request.canSign)
        assertEquals(owner, request.from)
        assertTrue(request.fields.any { it.value == "Hello TRON" })
    }

    @Test
    fun `parses utxo transfer and exposes review fields`() {
        val privateKey = ByteArray(32).also { it[31] = 1 }
        val address = ChainAddresses.dogecoinP2pkh(
            Secp256k1.compressedPublicKey(privateKey)
        )
        val raw = """
            {"method":"utxo_signTransaction","params":[{
              "chain":"DOGE",
              "inputs":[{
                "txid":"${"11".repeat(32)}","vout":0,
                "valueSat":100000,"address":"$address"
              }],
              "outputs":[{"address":"$address","valueSat":90000}]
            }]}
        """.trimIndent()
        val payload = DappSignPayload.parse(raw) as DappSignPayload.UtxoTransfer
        assertEquals(Chain.DOGE, payload.plan.chain)
        assertEquals(100_000L, payload.plan.totalInputSat)
        assertEquals(10_000L, payload.plan.feeSat)

        val request = DappDecoder.decode(raw)
        assertEquals("Dogecoin", request.chainName)
        assertEquals(address, request.from)
        assertTrue(request.fields.any { it.label == "手续费" })
        assertTrue(request.signable)
    }

    @Test
    fun `parses zcash transparent utxo transfer`() {
        val privateKey = ByteArray(32).also { it[31] = 1 }
        val address = ChainAddresses.zcashTransparentP2pkh(
            Secp256k1.compressedPublicKey(privateKey)
        )
        val raw = """
            {"method":"utxo_signTransaction","params":[{
              "chain":"ZEC",
              "inputs":[{
                "txid":"${"11".repeat(32)}","vout":0,
                "valueSat":100000,"address":"$address"
              }],
              "outputs":[{"address":"$address","valueSat":90000}]
            }]}
        """.trimIndent()
        val payload = DappSignPayload.parse(raw) as DappSignPayload.UtxoTransfer
        assertEquals(Chain.ZEC, payload.plan.chain)
        assertEquals(10_000L, payload.plan.feeSat)

        val request = DappDecoder.decode(raw)
        assertEquals("Zcash", request.chainName)
        assertEquals(address, request.from)
        assertTrue(request.signable)
    }

    @Test
    fun `rejects utxo transfer on unsupported chain`() {
        val raw = """
            {"method":"utxo_signTransaction","params":[{
              "chain":"BTC",
              "inputs":[{"txid":"${"11".repeat(32)}","vout":0,
                "valueSat":100000,"address":"bc1qtest"}],
              "outputs":[{"address":"bc1qtest","valueSat":90000}]
            }]}
        """.trimIndent()
        assertFailsWith<DappDecodeException> { DappSignPayload.parse(raw) }
    }

    private fun tronTransfer(owner: String, to: String, amount: Long): ByteArray {
        val value = listOf(
            tronBytesField(1, org.gapvault.core.chain.Hashes.hexToBytes(owner)),
            tronBytesField(2, org.gapvault.core.chain.Hashes.hexToBytes(to)),
            tronVarintField(3, amount)
        ).fold(ByteArray(0)) { acc, bytes -> acc + bytes }
        val contract = tronVarintField(1, 1) + tronBytesField(2, tronBytesField(2, value))
        return tronBytesField(1, byteArrayOf(0x00, 0x12)) +
            tronVarintField(2, 100) +
            tronBytesField(4, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)) +
            tronVarintField(8, 1_700_000_000_000L) +
            tronBytesField(11, contract) +
            tronVarintField(14, 1_699_999_999_000L)
    }

    private fun tronVarintField(field: Int, value: Long): ByteArray =
        tronVarint((field shl 3).toLong()) + tronVarint(value)

    private fun tronBytesField(field: Int, value: ByteArray): ByteArray =
        tronVarint(((field shl 3) or 2).toLong()) + tronVarint(value.size.toLong()) + value

    private fun tronVarint(value: Long): ByteArray {
        var current = value
        val out = mutableListOf<Byte>()
        while (true) {
            val byte = (current and 0x7f).toInt()
            current = current ushr 7
            if (current == 0L) {
                out += byte.toByte()
                break
            }
            out += (byte or 0x80).toByte()
        }
        return out.toByteArray()
    }

    @Test
    fun `hardhat mnemonic signs personal message recoverably`() {
        val words = "test test test test test test test test test test test junk"
        val key = EvmKey.fromMnemonic(words, "", EvmKey.DEFAULT_PATH)
        key.use {
            val digest = key.personalSign("Hello".toByteArray())
            assertEquals(65, digest.size)
            val recovered = EvmKey.recoverAddress(
                org.gapvault.core.evm.Keccak.keccak256(
                    ("\u0019Ethereum Signed Message:\n5Hello").toByteArray()
                ),
                digest
            )
            assertEquals(key.address(), recovered)
        }
    }

    @Test
    fun `parses typed data json`() {
        val typed = """{"types":{"EIP712Domain":[]},"primaryType":"EIP712Domain","domain":{},"message":{}}"""
        val raw = com.google.gson.JsonObject().apply {
            addProperty("method", "eth_signTypedData_v4")
            add(
                "params",
                com.google.gson.JsonArray().apply {
                    add(address)
                    add(typed)
                }
            )
        }.toString()
        val payload = DappSignPayload.parse(raw) as DappSignPayload.EvmTypedData
        assertEquals(address, payload.address)
        assertEquals(typed, payload.json)
    }

    @Test
    fun `parses ton nft transfer`() {
        val raw = """
            {"method":"ton_signTransaction","params":[{
              "kind":"nft_transfer",
              "from":"UQAUGur5EsUnRjaGADHOuNpsaTgto82lGpzbfyLm11ymwHON",
              "to":"UQBVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVR7q",
              "nftAddress":"0:${"ab".repeat(32)}",
              "responseDestination":"UQAUGur5EsUnRjaGADHOuNpsaTgto82lGpzbfyLm11ymwHON",
              "forwardTonNano":"1",
              "amountNano":"50000000",
              "seqno":"1",
              "validUntil":"1700000000"
            }]}
        """.trimIndent()

        val payload = DappSignPayload.parse(raw) as DappSignPayload.TonNftTransferRequest
        assertEquals("0:${"ab".repeat(32)}", payload.nft.nftAddress)
        assertEquals(50_000_000L, payload.nft.amountNano)
        assertEquals(1L, payload.nft.forwardTonNano)
        assertEquals(1L, payload.nft.seqno)
    }
}
