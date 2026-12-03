package org.gapvault.cold.vault

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import org.gapvault.cold.auth.AuthGrant
import org.gapvault.cold.auth.SensitiveAction
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.core.chain.ChainAccountDeriver
import org.gapvault.core.chain.Hashes
import org.gapvault.core.cosmos.CosmosTransaction
import org.gapvault.core.solana.SolanaTransaction
import org.gapvault.core.ton.TonWalletV4R2
import org.gapvault.core.xrp.XrpPayment
import org.gapvault.core.xrp.XrpTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 真机签名链路测试：创建保险库、派生种子账户、构造请求并由冷端签名。
 *
 * 测试会清空设备上的冷端保险库，仅用于专用测试机。
 */
class NativeSigningInstrumentedTest {

    private lateinit var session: VaultSession
    private lateinit var seedId: String

    private val password = "gapvault-test-123".toCharArray()
    private val mnemonic = "abandon abandon abandon abandon abandon abandon " +
        "abandon abandon abandon abandon abandon about"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        session = VaultSession(context)
        // 防呆：真机上已有真实保险库时拒绝自动 wipe，除非显式传 -e wipeAllowed=true
        val wipeAllowed = androidx.test.platform.app.InstrumentationRegistry
            .getArguments().getString("wipeAllowed") == "true"
        check(wipeAllowed || !session.hasVault) {
            "真机上存在真实保险库；仪器化测试会清空数据。请先手动备份并清除，" +
                "或以 -e wipeAllowed=true 显式允许。"
        }
        runCatching { session.wipe(AuthGrant.issue(SensitiveAction.WIPE_VAULT)) }
        session.create(password.copyOf())
        seedId = session.importSeed("instrumented", mnemonic).id
    }

    @After
    fun tearDown() {
        runCatching { session.wipe(AuthGrant.issue(SensitiveAction.WIPE_VAULT)) }
        session.close()
    }

    @Test
    fun chainAccountsExposePublicKeys() {
        listOf(Chain.SOLANA, Chain.COSMOS, Chain.XRP, Chain.TON).forEach { chain ->
            val account = account(chain)
            assertTrue(account.publicKeyHex.length in 64..130)
        }
    }

    @Test
    fun solanaRejectsForeignPayer() {
        val foreign = Base58.encode(ByteArray(32) { 0x55 })
        val to = Base58.encode(ByteArray(32) { 0x44 })
        val blockhash = Base58.encode(ByteArray(32) { 0x33 })
        val message = SolanaTransaction.buildMessage(foreign, to, 1_000, blockhash)
        val raw = JSONObject()
            .put("method", "solana_signTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("message", encode(message))
                        .put("from", foreign)
                )
            )
            .toString()

        val error = runCatching {
            session.signDapp(seedId, null, raw, acknowledgeRisks = true)
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().isNotBlank())
    }

    @Test
    fun solanaTransferSignsOnDevice() {
        val account = account(Chain.SOLANA)
        val to = Base58.encode(ByteArray(32) { 0x44 })
        val blockhash = Base58.encode(ByteArray(32) { 0x33 })
        val message = SolanaTransaction.buildMessage(account.address, to, 1_000, blockhash)
        val raw = JSONObject()
            .put("method", "solana_signTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("message", encode(message))
                        .put("from", account.address)
                )
            )
            .toString()

        val result = session.signDapp(seedId, null, raw, acknowledgeRisks = true)
        assertEquals(account.address, result.address)
        val signed = Base64.decode(result.signature, Base64.DEFAULT)
        assertEquals(0x01, signed[0].toInt())
        assertArrayEquals(message, signed.copyOfRange(65, signed.size))
    }

    @Test
    fun cosmosTransferSignsOnDevice() {
        val account = account(Chain.COSMOS)
        val to = "cosmos12vfxp232rx0z9rzn0hay9jptagk8c86dn5t56m"
        val unsigned = CosmosTransaction.buildTransfer(
            chainId = "cosmoshub-4",
            accountNumber = 42,
            sequence = 7,
            from = account.address,
            to = to,
            denom = "uatom",
            amount = "1000",
            feeDenom = "uatom",
            feeAmount = "5000",
            gasLimit = 200_000,
            memo = "",
            publicKey = Hashes.hexToBytes(requireNotNull(account.publicKeyHex))
        )
        val raw = JSONObject()
            .put("method", "cosmos_signTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("chainId", "cosmoshub-4")
                        .put("accountNumber", "42")
                        .put("body", encode(unsigned.body))
                        .put("authInfo", encode(unsigned.authInfo))
                        .put("from", account.address)
                )
            )
            .toString()

        val result = session.signDapp(seedId, null, raw, acknowledgeRisks = true)
        assertEquals(account.address, result.address)
        assertEquals(64, CosmosTransaction.transactionHash(result.signature).length)
    }

    @Test
    fun xrpPaymentSignsOnDevice() {
        val account = account(Chain.XRP)
        val payment = XrpPayment(
            account = account.address,
            destination = "rwXPtizYUQec3WAetRKB16GW56mW5Q4GMa",
            amountDrops = 1_000,
            feeDrops = 12,
            sequence = 1,
            lastLedgerSequence = 100,
            destinationTag = 99
        )
        val raw = JSONObject()
            .put("method", "xrp_signTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("account", payment.account)
                        .put("destination", payment.destination)
                        .put("amountDrops", payment.amountDrops.toString())
                        .put("feeDrops", payment.feeDrops.toString())
                        .put("sequence", payment.sequence.toString())
                        .put("lastLedgerSequence", payment.lastLedgerSequence.toString())
                        .put("destinationTag", payment.destinationTag.toString())
                )
            )
            .toString()

        val result = session.signDapp(seedId, null, raw, acknowledgeRisks = true)
        assertEquals(account.address, result.address)
        assertEquals(64, XrpTransaction.txHash(result.signature).length)
    }

    @Test
    fun tonTransferSignsOnDevice() {
        val account = account(Chain.TON)
        val destination = "UQBVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVR7q"
        val raw = JSONObject()
            .put("method", "ton_signTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("from", account.address)
                        .put("to", destination)
                        .put("amountNano", "100000000")
                        .put("seqno", "1")
                        .put("validUntil", (System.currentTimeMillis() / 1000 + 90).toString())
                        .put("stateInit", false)
                )
            )
            .toString()

        val result = session.signDapp(seedId, null, raw, acknowledgeRisks = true)
        assertEquals(account.address, result.address)
        assertTrue(result.signature.isNotEmpty())
        assertTrue(TonWalletV4R2.address(
            Hashes.hexToBytes(requireNotNull(account.publicKeyHex))
        ).format(bounceable = false) == result.address)
    }

    @Test
    fun evmTransferSignsOnDevice() {
        val account = account(Chain.EVM)
        val raw = JSONObject()
            .put("method", "eth_sendTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("from", account.address)
                        .put("to", "0x4444444444444444444444444444444444444444")
                        .put("value", "0x1")
                        .put("nonce", "0x1")
                        .put("gas", "0x5208")
                        .put("gasPrice", "0x3b9aca00")
                        .put("chainId", "1")
                )
            )
            .toString()

        val result = session.signDapp(seedId, null, raw, acknowledgeRisks = true)
        assertEquals(account.address, result.address)
        assertTrue(result.signature.startsWith("0x"))
        assertTrue(result.signature.length > 100)
    }

    @Test
    fun utxoTransfersSignOnDevice() {
        listOf(Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC).forEach { chain ->
            val account = account(chain)
            val raw = JSONObject()
                .put("method", "utxo_signTransaction")
                .put(
                    "params",
                    JSONArray().put(
                        JSONObject()
                            .put("chain", chain.id)
                            .put(
                                "inputs",
                                JSONArray().put(
                                    JSONObject()
                                        .put("txid", "11".repeat(32))
                                        .put("vout", 0)
                                        .put("valueSat", 100_000)
                                        .put("address", account.address)
                                )
                            )
                            .put(
                                "outputs",
                                JSONArray().put(
                                    JSONObject()
                                        .put("address", account.address)
                                        .put("valueSat", 90_000)
                                )
                            )
                            .put("lockTime", 0)
                    )
                )
                .toString()

            val result = session.signDapp(seedId, null, raw, acknowledgeRisks = true)
            assertEquals(chain.name, account.address, result.address)
            assertTrue("${chain.name} 签名长度", result.signature.length > 100)
            when (chain) {
                Chain.ZEC -> {
                    assertTrue(result.signature.startsWith("050000800a27a726d90a1977"))
                    assertTrue(result.signature.endsWith("000000"))
                }
                Chain.LTC -> assertTrue(result.signature.startsWith("020000000001"))
                else -> assertTrue(result.signature.startsWith("02000000"))
            }
        }
    }

    @Test
    fun tronTransferSignsOnDevice() {
        val account = account(Chain.TRON)
        val ownerHex = Hashes.bytesToHex(Base58.decodeCheck(account.address))
        val toHex = "41" + "22".repeat(20)
        val amount = 1_000_000L
        val rawData = tronTransfer(ownerHex, toHex, amount)
        val txId = MessageDigest.getInstance("SHA-256").digest(rawData)
            .joinToString("") { "%02x".format(it) }
        val display = JSONObject()
            .put(
                "contract",
                JSONArray().put(
                    JSONObject()
                        .put("type", "TransferContract")
                        .put(
                            "parameter",
                            JSONObject().put(
                                "value",
                                JSONObject()
                                    .put("owner_address", ownerHex)
                                    .put("to_address", toHex)
                                    .put("amount", amount)
                            )
                        )
                )
            )
            .put("ref_block_bytes", "0012")
            .put("ref_block_num", 100)
            .put("ref_block_hash", "0102030405060708")
            .put("expiration", 1_700_000_000_000L)
            .put("timestamp", 1_699_999_999_000L)
        val raw = JSONObject()
            .put("method", "tron_signTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("raw_data", display)
                        .put("raw_data_hex", Hashes.bytesToHex(rawData))
                        .put("txID", txId)
                )
            )
            .toString()

        val result = session.signDapp(seedId, null, raw, acknowledgeRisks = true)
        assertEquals(account.address, result.address)
        assertTrue(result.signature.startsWith("0x"))
        assertEquals(132, result.signature.length)
    }

    private fun account(chain: Chain): ChainAccount =
        ChainAccountDeriver.derive(mnemonic.split(' '), chain)

    private fun tronTransfer(owner: String, to: String, amount: Long): ByteArray {
        val value = listOf(
            tronBytesField(1, Hashes.hexToBytes(owner)),
            tronBytesField(2, Hashes.hexToBytes(to)),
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

    private fun encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)
}
