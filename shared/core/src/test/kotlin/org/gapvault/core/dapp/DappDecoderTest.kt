package org.gapvault.core.dapp

import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Ed25519Key
import org.gapvault.core.chain.Hashes
import org.gapvault.core.cosmos.CosmosTransaction
import org.gapvault.core.solana.SolanaTransaction
import org.gapvault.core.util.Base64Codec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DappDecoderTest {

    private val address = "0x1111111111111111111111111111111111111111"
    private val spender = "0x2222222222222222222222222222222222222222"

    @Test
    fun `decodes walletconnect native transfer`() {
        val raw = """
            {
              "topic": "abc",
              "chainId": "eip155:1",
              "verifyContext": {"origin": "https://app.example"},
              "request": {
                "method": "eth_sendTransaction",
                "params": [{
                  "from": "$address",
                  "to": "0x3333333333333333333333333333333333333333",
                  "value": "0xde0b6b3a7640000",
                  "gas": "0x5208",
                  "maxFeePerGas": "0x3b9aca00",
                  "nonce": "0x1"
                }]
              }
            }
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals(DappProtocol.WALLETCONNECT, request.protocol)
        assertEquals(DappMethod.SEND_TRANSACTION, request.method)
        assertEquals("Ethereum", request.chainName)
        assertEquals("https://app.example", request.origin)
        assertEquals("1 ETH", request.amount)
        assertTrue(request.canSign)
        assertTrue(request.fields.any { it.label == "Gas 上限" && it.value == "21000" })
    }

    @Test
    fun `decodes erc20 transfer`() {
        val data = "0xa9059cbb" +
            "000000000000000000000000" + "d8da6bf26964af9d7eed9e03e53415d37aa96045" +
            "0000000000000000000000000000000000000000000000000de0b6b3a7640000"
        val raw = """
            {"method":"eth_sendTransaction","params":[{
              "from":"$address",
              "to":"0x4444444444444444444444444444444444444444",
              "value":"0x0",
              "data":"$data"
            }],"chainId":"0x1"}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertTrue(request.canSign)
        assertTrue(request.fields.any { it.label == "操作" && it.value == "代币转账" })
        assertTrue(request.fields.any { it.label == "数量" && it.value == "1000000000000000000" })
        assertTrue(request.fields.any { it.value == "0xd8da6bf26964af9d7eed9e03e53415d37aa96045" })
    }

    @Test
    fun `flags infinite erc20 approval`() {
        val data = "0x095ea7b3" +
            "000000000000000000000000" + spender.removePrefix("0x") +
            "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
        val raw = """
            {"method":"eth_sendTransaction","params":[{
              "from":"$address",
              "to":"0x4444444444444444444444444444444444444444",
              "data":"$data"
            }],"chainId":1}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertTrue(request.risks.contains(DappRisk.UNLIMITED_APPROVAL))
        assertTrue(request.requiresAcknowledgment)
        assertTrue(request.canSign)
    }

    @Test
    fun `flags unknown contract selector as unknown transaction`() {
        val data = "0xdeadbeef" + "00".repeat(64)
        val raw = """
            {"method":"eth_sendTransaction","params":[{
              "from":"$address",
              "to":"0x4444444444444444444444444444444444444444",
              "data":"$data"
            }]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertTrue(request.risks.contains(DappRisk.UNDECODED_CALL))
        assertEquals(DappRecognition.UNKNOWN, request.recognition)
        assertEquals(data, request.rawData)
        assertTrue(request.canSign)
        assertTrue(request.requiresAcknowledgment)
    }

    @Test
    fun `unknown method remains unsignable`() {
        val raw = """
            {"method":"eth_sendRawTransaction","params":["0xdeadbeef"]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals(DappRecognition.UNKNOWN, request.recognition)
        assertFalse(request.canSign)
    }

    @Test
    fun `decodes personal sign message`() {
        val raw = """
            {"method":"personal_sign","params":["0x48656c6c6f","$address"],"chainId":"eip155:1"}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals(DappMethod.PERSONAL_SIGN, request.method)
        assertEquals(address, request.from)
        assertTrue(request.fields.any { it.label == "消息内容" && it.value == "Hello" })
        assertTrue(request.canSign)
    }

    @Test
    fun `personal sign keeps address-like message in message slot`() {
        val message = "0x" + "ab".repeat(20)
        val raw = """
            {"method":"personal_sign","params":["$message","$address"],"chainId":"eip155:1"}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals(address, request.from)
        assertTrue(request.fields.any { it.value == message })
        val payload = DappSignPayload.parse(raw) as DappSignPayload.EvmMessage
        assertEquals(address, payload.address)
        assertEquals(20, payload.message.size)
        assertTrue(payload.message.all { (it.toInt() and 0xff) == 0xab })
    }

    @Test
    fun `blocks eth sign blind signing`() {
        val raw = """
            {"method":"eth_sign","params":["$address","0x1234"]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertTrue(request.risks.contains(DappRisk.BLIND_SIGNING))
        assertFalse(request.canSign)
    }

    @Test
    fun `decodes eip712 typed data`() {
        val typed = """
            {
              "types": {
                "EIP712Domain": [
                  {"name":"name","type":"string"},
                  {"name":"version","type":"string"},
                  {"name":"chainId","type":"uint256"},
                  {"name":"verifyingContract","type":"address"}
                ],
                "Mail": [
                  {"name":"from","type":"Person"},
                  {"name":"contents","type":"string"}
                ],
                "Person": [
                  {"name":"name","type":"string"},
                  {"name":"wallet","type":"address"}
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
                "from": {"name":"Cow","wallet":"0xCD2a3d9F938E13CD947Ec05AbC7FE734Df8DD826"},
                "contents": "Hello, Bob!"
              }
            }
        """.trimIndent()
        val params = com.google.gson.JsonArray().apply {
            add(address)
            add(com.google.gson.JsonParser.parseString(typed))
        }
        val raw = com.google.gson.JsonObject().apply {
            addProperty("method", "eth_signTypedData_v4")
            add("params", params)
            addProperty("chainId", "eip155:1")
        }.toString()

        val request = DappDecoder.decode(raw)
        assertEquals(DappMethod.SIGN_TYPED_DATA, request.method)
        assertEquals("1", request.chainId)
        assertTrue(request.fields.any { it.label == "域名" && it.value == "Ether Mail" })
        assertTrue(request.fields.any { it.label == "contents" && it.value == "Hello, Bob!" })
        assertTrue(request.canSign)
    }

    @Test
    fun `decodes ton connect transfer`() {
        val raw = """
            {
              "validUntil": 1658253458,
              "network": "-239",
              "from": "0:1111111111111111111111111111111111111111111111111111111111111111",
              "messages": [{
                "address": "EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N",
                "amount": "1000000000"
              }]
            }
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals(DappProtocol.TON_CONNECT, request.protocol)
        assertEquals(DappMethod.SEND_TRANSACTION, request.method)
        assertEquals("1 TON", request.amount)
        assertEquals(DappRecognition.UNKNOWN, request.recognition)
        assertFalse(request.canSign)
        assertTrue(request.fields.any { it.label == "签名支持" })
    }

    @Test
    fun `blocks ton testnet request`() {
        val raw = """
            {"network":"-3","messages":[{"address":"0:abc","amount":"1"}]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertTrue(request.risks.contains(DappRisk.TESTNET))
        assertFalse(request.canSign)
    }

    @Test
    fun `decodes tron transfer`() {
        val raw = """
            {
              "action": "sendTransaction",
              "payload": {
                "transaction": {
                  "txID": "abc123",
                  "raw_data": {
                    "contract": [{
                      "type": "TransferContract",
                      "parameter": {
                        "value": {
                          "owner_address": "41aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                          "to_address": "41bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                          "amount": 1000000
                        }
                      }
                    }],
                    "fee_limit": 2000000,
                    "expiration": 1700000000000
                  }
                }
              }
            }
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals(DappProtocol.TRONLINK, request.protocol)
        assertEquals("1 TRX", request.amount)
        assertEquals("TRON", request.chainName)
        assertTrue(request.canSign)
    }

    @Test
    fun `decodes tron contract call`() {
        val data = "0xa9059cbb" +
            "000000000000000000000000" + spender.removePrefix("0x") +
            "0000000000000000000000000000000000000000000000000000000000000064"
        val raw = """
            {
              "txID": "tx1",
              "raw_data": {
                "contract": [{
                  "type": "TriggerSmartContract",
                  "parameter": {
                    "value": {
                      "owner_address": "41aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                      "contract_address": "41cccccccccccccccccccccccccccccccccccccccc",
                      "data": "$data"
                    }
                  }
                }]
              }
            }
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertTrue(request.fields.any { it.label == "操作" && it.value == "代币转账" })
        assertTrue(request.canSign)
    }

    @Test
    fun `decodes keeper waves transfer`() {
        val raw = """
            {
              "type": 4,
              "version": 2,
              "senderPublicKey": "7a1b",
              "recipient": "3PJaDyprvekvPXPuAtxrapacuDJopgJRaU3",
              "amount": 100000000,
              "fee": 100000,
              "attachment": "",
              "timestamp": 1700000000000
            }
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals(DappProtocol.KEEPER, request.protocol)
        assertEquals("1 WAVES", request.amount)
        assertTrue(request.canSign)
    }

    @Test
    fun `decodes walletconnect pairing`() {
        val request = DappDecoder.decode(
            "wc:7f6e5d4c3b2a1f0e@2?relay-protocol=irn&symKey=abcdef"
        )
        assertEquals(DappMethod.CONNECT, request.method)
        assertEquals("7f6e5d4c3b2a1f0e", request.fields.first { it.label == "会话主题" }.value)
        assertFalse(request.canSign)
    }

    @Test
    fun `envelope round trip`() {
        val raw = """{"method":"personal_sign","params":["0x48656c6c6f","$address"]}"""
        val request = DappDecoder.decode(raw)
        val envelope = DappEnvelope.encode(request)
        val payload = DappEnvelope.decode(envelope)
        assertEquals(DappProtocol.WALLETCONNECT, payload.protocol)
        assertEquals(raw, payload.raw)
        assertEquals("Hello", DappDecoder.decode(envelope).fields
            .first { it.label == "消息内容" }.value)
    }

    @Test
    fun `rejects malformed json`() {
        assertFailsWith<DappDecodeException> { DappDecoder.decode("{not json") }
    }

    @Test
    fun `flags contract creation`() {
        val raw = """
            {"method":"eth_sendTransaction","params":[{
              "from":"$address",
              "data":"0x60006000"
            }]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertTrue(request.risks.contains(DappRisk.CONTRACT_CREATION))
        assertNotNull(request.fields.firstOrNull { it.label == "接收方" })
    }

    @Test
    fun `decodes solana native transfer`() {
        val seed = ByteArray(32) { 0x22 }
        val from = Ed25519Key.fromSeed(seed.copyOf()).use { Base58.encode(it.publicKey()) }
        val to = Base58.encode(ByteArray(32) { 0x44 })
        val blockhash = Base58.encode(ByteArray(32) { 0x33 })
        val message = SolanaTransaction.buildMessage(from, to, 123_456_789, blockhash)
        val raw = """
            {"method":"solana_signTransaction","params":[{
              "message":"${Base64Codec.encode(message)}",
              "from":"$from"
            }]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals("Solana", request.chainName)
        assertEquals("0.123456789 SOL", request.amount)
        assertEquals(from, request.from)
        assertEquals(to, request.to)
        assertTrue(request.canSign)
    }

    @Test
    fun `decodes cosmos bank send`() {
        val publicKey =
            Hashes.hexToBytes("034f355bdcb7cc0af728ef3cceb9615d90684bb5b2ca5f859ab0f0b704075871aa")
        val from = "cosmos1l3e9pgs3mmwuwrh95fecme0s0qtn2880f2jmfe"
        val to = "cosmos12vfxp232rx0z9rzn0hay9jptagk8c86dn5t56m"
        val unsigned = CosmosTransaction.buildTransfer(
            "cosmoshub-4", 42, 7, from, to, "uatom", "1234567",
            "uatom", "5000", 200_000, "gv-test", publicKey
        )
        val raw = """
            {"method":"cosmos_signTransaction","params":[{
              "chainId":"cosmoshub-4",
              "accountNumber":"42",
              "body":"${Base64Codec.encode(unsigned.body)}",
              "authInfo":"${Base64Codec.encode(unsigned.authInfo)}",
              "from":"$from"
            }]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals("Cosmos", request.chainName)
        assertEquals("1234567 uatom", request.amount)
        assertTrue(request.canSign)
        assertTrue(request.fields.any { it.label == "Memo" && it.value == "gv-test" })
    }

    @Test
    fun `decodes xrp payment`() {
        val raw = """
            {"method":"xrp_signTransaction","params":[{
              "account":"rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh",
              "destination":"rwXPtizYUQec3WAetRKB16GW56mW5Q4GMa",
              "amountDrops":"1234567",
              "feeDrops":"12",
              "sequence":"7",
              "lastLedgerSequence":"12345",
              "destinationTag":"99"
            }]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals("XRP Ledger", request.chainName)
        assertEquals("1.234567 XRP", request.amount)
        assertTrue(request.canSign)
        assertTrue(request.fields.any { it.label == "目的标签" && it.value == "99" })
    }

    @Test
    fun `decodes ton v4r2 transfer`() {
        val raw = """
            {"method":"ton_signTransaction","params":[{
              "from":"UQAUGur5EsUnRjaGADHOuNpsaTgto82lGpzbfyLm11ymwHON",
              "to":"UQBVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVR7q",
              "amountNano":"1000000000",
              "seqno":"1",
              "validUntil":"1700000000",
              "stateInit":false
            }]}
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals("TON", request.chainName)
        assertEquals("1 TON", request.amount)
        assertTrue(request.canSign)
        assertTrue(request.fields.any { it.label == "钱包状态" && it.value == "已激活" })
    }

    @Test
    fun `permission update requires risk confirmation but is signable`() {
        val ownerHex = "41" + "11".repeat(20)
        val raw = """
            {
              "method": "tron_signTransaction",
              "chainId": "tron:mainnet",
              "params": [{
                "txID": "${"00".repeat(32)}",
                "raw_data": {
                  "contract": [{
                    "type": "AccountPermissionUpdateContract",
                    "parameter": {"value": {
                      "owner_address": "$ownerHex",
                      "owner": {
                        "type": 0, "id": 0, "permission_name": "owner", "threshold": 2,
                        "keys": [
                          {"address": "$ownerHex", "weight": 1},
                          {"address": "$ownerHex", "weight": 1}
                        ]
                      },
                      "actives": [{
                        "type": 2, "id": 2, "permission_name": "active", "threshold": 1,
                        "operations": "7fff1fc0033e0000000000000000000000000000000000000000000000000000",
                        "keys": [{"address": "$ownerHex", "weight": 1}]
                      }]
                    }}
                  }]
                }
              }]
            }
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertEquals(DappMethod.SIGN_TRANSACTION, request.method)
        assertTrue(request.signable)
        assertTrue(request.canSign)
        assertTrue(request.risks.contains(DappRisk.PERMISSION_CHANGE))
        assertTrue(request.requiresAcknowledgment)
        assertEquals(DappRecognition.UNKNOWN, request.recognition)
        assertTrue(request.fields.any { it.label == "Owner 权限 阈值" && it.value == "2" })
        assertTrue(
            request.fields.any {
                it.label == "Active 权限 1 操作" && it.value.startsWith("允许")
            }
        )
    }

    @Test
    fun `permission update without owner permission is blocked`() {
        val ownerHex = "41" + "11".repeat(20)
        val raw = """
            {
              "method": "tron_signTransaction",
              "params": [{
                "txID": "${"00".repeat(32)}",
                "raw_data": {
                  "contract": [{
                    "type": "AccountPermissionUpdateContract",
                    "parameter": {"value": {"owner_address": "$ownerHex"}}
                  }]
                }
              }]
            }
        """.trimIndent()

        val request = DappDecoder.decode(raw)
        assertTrue(request.risks.contains(DappRisk.MALFORMED_PAYLOAD))
        assertFalse(request.canSign)
    }
}
