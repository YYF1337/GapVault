package org.gapvault.cold.vault

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.gapvault.cold.auth.AuthGrant
import org.gapvault.cold.auth.SensitiveAction
import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccountDeriver
import org.gapvault.core.dapp.DappDecoder
import org.gapvault.core.dapp.DappRecognition
import org.gapvault.core.solana.SolanaTransaction
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 真机验证钱包元数据、地址索引与自动匹配签名。 */
class WalletManagementInstrumentedTest {

    private lateinit var session: VaultSession
    private lateinit var seedId: String
    private val password = "gapvault-test-123".toCharArray()
    private val words = (
        "abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon about"
        ).split(' ')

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
        seedId = session.importSeed("旧名称", words.joinToString(" ")).id
    }

    @After
    fun tearDown() {
        runCatching { session.wipe(AuthGrant.issue(SensitiveAction.WIPE_VAULT)) }
        session.close()
    }

    @Test
    fun metadataAndAddressIndexSurviveReload() {
        session.renameSeed(seedId, "主钱包", "主要资产管理")
        val first = session.addSeedAccount(seedId, Chain.SOLANA)
        val second = session.addSeedAccount(seedId, Chain.SOLANA)
        assertEquals(0, first.index)
        assertEquals(1, second.index)
        session.renameSeedAccount(seedId, Chain.SOLANA, 1, "交易地址", "日常转账")
        assertEquals("主钱包", session.seeds().single().label)
        assertEquals("主要资产管理", session.seeds().single().note)

        session.removeSeedAccount(
            seedId,
            Chain.SOLANA,
            1,
            AuthGrant.issue(SensitiveAction.DELETE_ADDRESS)
        )
        val third = session.addSeedAccount(seedId, Chain.SOLANA)
        assertEquals("已分配索引不得复用", 2, third.index)

        session.lock()
        assertTrue(session.unlockWithPassword(password.copyOf()))
        val reloaded = session.seeds().single()
        assertEquals("主钱包", reloaded.label)
        assertEquals("主要资产管理", reloaded.note)
        assertEquals(listOf(0, 2), session.seedAccountList(seedId, Chain.SOLANA).map { it.index })
    }

    @Test
    fun autoMatchesSecondDerivedAddress() {
        val first = session.addSeedAccount(seedId, Chain.SOLANA)
        val second = session.addSeedAccount(seedId, Chain.SOLANA)
        val destination = Base58.encode(ByteArray(32) { 0x44 })
        val blockhash = Base58.encode(ByteArray(32) { 0x33 })
        val message = SolanaTransaction.buildMessage(second.address, destination, 1_000, blockhash)
        val raw = JSONObject()
            .put("method", "solana_signTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("message", android.util.Base64.encodeToString(message, android.util.Base64.NO_WRAP))
                        .put("from", second.address)
                )
            )
            .toString()

        val request = DappDecoder.decode(raw)
        val matched = session.matchDappAccount(raw, request)
        assertEquals(second.address, matched.address)
        assertEquals(1, matched.seedIndex)
        assertEquals(seedId, matched.seedId)
        assertTrue(matched.address != first.address)

        val signature = session.signDapp(
            seedId = matched.seedId,
            keyId = null,
            raw = raw,
            acknowledgeRisks = true,
            seedIndex = matched.seedIndex
        )
        assertTrue(signature.signature.isNotBlank())
    }

    @Test
    fun btcSingleSigWalletsDeriveAddresses() {
        val prefixes = mapOf(
            BtcAddressType.LEGACY to "1",
            BtcAddressType.NESTED_SEGWIT to "3",
            BtcAddressType.NATIVE_SEGWIT to "bc1q",
            BtcAddressType.TAPROOT to "bc1p"
        )
        prefixes.forEach { (type, prefix) ->
            val profile = session.createSingleSigWallet("btc-${type.name}", seedId, type)
            val receive = session.singleSigReceiveAddress(profile, 0)
            val change = session.singleSigChangeAddress(profile, 0)
            assertTrue("${type.name} 收款地址: $receive", receive.startsWith(prefix))
            assertTrue("${type.name} 找零地址: $change", change.startsWith(prefix))
            assertTrue("${type.name} 收款与找零地址重复", receive != change)
        }
    }

    @Test
    fun unknownEvmTransactionRequiresExplicitAck() {
        val account = ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 2)
        val raw = JSONObject()
            .put("method", "eth_sendTransaction")
            .put(
                "params",
                JSONArray().put(
                    JSONObject()
                        .put("from", account.address)
                        .put("to", "0x4444444444444444444444444444444444444444")
                        .put("value", "0x0")
                        .put("nonce", "0x1")
                        .put("gas", "0x5208")
                        .put("gasPrice", "0x3b9aca00")
                        .put("chainId", "1")
                        .put("data", "0xdeadbeef" + "00".repeat(64))
                )
            )
            .toString()
        val request = DappDecoder.decode(raw)
        assertEquals(DappRecognition.UNKNOWN, request.recognition)
        assertTrue(request.canSign)
        assertTrue(request.requiresAcknowledgment)

        val withoutAck = runCatching {
            session.signDapp(seedId, null, raw, acknowledgeRisks = false, seedIndex = 2)
        }
        assertTrue(withoutAck.isFailure)

        val signed = session.signDapp(
            seedId,
            null,
            raw,
            acknowledgeRisks = true,
            seedIndex = 2
        )
        assertTrue(signed.signature.startsWith("0x"))
    }
}
