package org.gapvault.view.dapp

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccountDeriver
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** 真机网络测试：节点、解析器与 UTXO 查询。 */
class LiveRpcInstrumentedTest {

    private val words = (
        "abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon about"
        ).split(' ')

    @Before
    fun attachStrings() {
        RpcStrings.attach(ApplicationProvider.getApplicationContext<Context>())
    }

    @Test
    fun solanaNodeResponds() {
        val blockhash = SolanaRpc.latestBlockhash("https://solana-rpc.publicnode.com")
        assertTrue(blockhash.length >= 32)
        val balance = SolanaRpc.balance(
            "https://solana-rpc.publicnode.com",
            "11111111111111111111111111111111"
        )
        assertTrue(balance.signum() >= 0)
    }

    @Test
    fun cosmosNodeResponds() {
        val chainId = CosmosRpc.chainId("https://cosmos-rest.publicnode.com")
        assertTrue(chainId.isNotBlank())
        val balance = CosmosRpc.balance(
            "https://cosmos-rest.publicnode.com",
            "cosmos1l3e9pgs3mmwuwrh95fecme0s0qtn2880f2jmfe"
        )
        assertTrue(balance.signum() >= 0)
    }

    @Test
    fun xrpNodeResponds() {
        val fee = XrpRpc.feeDrops("https://xrpl.ws")
        assertTrue(fee > 0)
        val account = XrpRpc.account("https://xrpl.ws", "rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh")
        assertTrue(account.sequence > 0)
        assertTrue(account.currentLedger > 0)
        assertTrue(account.balanceDrops.signum() > 0)
    }

    @Test
    fun tonNodeResponds() {
        val state = TonRpc.wallet(
            "https://toncenter.com/api/v2",
            "UQAUGur5EsUnRjaGADHOuNpsaTgto82lGpzbfyLm11ymwHON"
        )
        assertTrue(state.balance.signum() >= 0)
        assertTrue(state.seqno >= 0)
    }

    @Test
    fun litecoinAndDogecoinUtxoNodesRespond() {
        listOf(Chain.LTC, Chain.DOGE).forEach { chain ->
            val address = ChainAccountDeriver.derive(words, chain).address
            val utxos = UtxoRpc.utxos(chain, address)
            assertValid(chain, utxos)
        }
    }

    @Test
    fun blockchairUtxoNodesRespond() {
        listOf(Chain.BCH, Chain.ZEC).forEach { chain ->
            val address = ChainAccountDeriver.derive(words, chain).address
            val utxos = blockchairQuery(chain, address)
            assertValid(chain, utxos)
        }
        val zecUtxos = blockchairQuery(Chain.ZEC, "t1SzbuFRuPa5upV6c9ZgKb9V7fxn2b8NAKg")
        assertTrue(zecUtxos.isNotEmpty())
    }

    private fun blockchairQuery(chain: Chain, address: String): List<UtxoRpc.UtxoRef> =
        try {
            UtxoRpc.utxos(chain, address)
        } catch (error: IllegalStateException) {
            val message = error.message.orEmpty()
            val rateLimited = message.contains("430") ||
                message.contains("blacklist", ignoreCase = true) ||
                message.contains("rate limit", ignoreCase = true)
            assumeTrue("Blockchair 限流，跳过 ${chain.name} 查询：$message", !rateLimited)
            throw error
        }

    private fun assertValid(chain: Chain, utxos: List<UtxoRpc.UtxoRef>) {
        assertTrue(
            "${chain.name} UTXO 返回格式非法",
            utxos.all { it.txid.length == 64 && it.valueSat > 0 && it.vout >= 0 }
        )
    }
}
