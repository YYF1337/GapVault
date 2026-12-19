package org.gapvault.view.dapp

import org.gapvault.core.chain.Chain
import org.json.JSONObject
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 只读账户链余额解析的单元测试；不访问网络。 */
class AccountChainRpcTest {

    @Test
    fun parsesLargeYoctoNearAmount() {
        assertEquals(
            BigInteger("2500000000000000000000000"),
            AccountChainRpcSupport.parseAmount("2500000000000000000000000")
        )
    }

    @Test
    fun parsesZeroBalance() {
        assertEquals(BigInteger.ZERO, AccountChainRpcSupport.parseAmount("0"))
    }

    @Test
    fun trimsWhitespaceFromNodeResponse() {
        assertEquals(BigInteger("42"), AccountChainRpcSupport.parseAmount(" 42\n"))
    }

    @Test
    fun rejectsBlankAmount() {
        assertFailsWith<IllegalStateException> {
            AccountChainRpcSupport.parseAmount(null)
        }
        assertFailsWith<IllegalStateException> {
            AccountChainRpcSupport.parseAmount("   ")
        }
    }

    @Test
    fun rejectsNonNumericAmount() {
        assertFailsWith<IllegalStateException> {
            AccountChainRpcSupport.parseAmount("not-a-number")
        }
        assertFailsWith<IllegalStateException> {
            AccountChainRpcSupport.parseAmount("1.5")
        }
    }

    @Test
    fun decimalsMatchChainSpecs() {
        assertEquals(24, AccountChainRpcSupport.decimals(Chain.NEAR))
        assertEquals(9, AccountChainRpcSupport.decimals(Chain.SUI))
        assertEquals(8, AccountChainRpcSupport.decimals(Chain.APTOS))
        assertEquals(0, AccountChainRpcSupport.decimals(Chain.BTC))
    }

    @Test
    fun readOnlyChainSetIsStable() {
        val chains = setOf(Chain.NEAR, Chain.SUI, Chain.APTOS, Chain.FILECOIN, Chain.HBAR, Chain.XLM)
        assertEquals(chains, AccountChainRpcSupport.chains)
        chains.forEach {
            assertEquals(false, it.supportsSigning)
            assertEquals(true, AccountChainRpcSupport.endpoint(it).startsWith("https://"))
        }
        assertEquals(7, AccountChainRpcSupport.decimals(Chain.XLM))
        assertEquals(18, AccountChainRpcSupport.decimals(Chain.FILECOIN))
        assertEquals(8, AccountChainRpcSupport.decimals(Chain.HBAR))
    }

    @Test
    fun stellarSelectsNativeBalanceAndPreservesStroops() {
        val json = JSONObject("""{"account_id":"G1","balances":[
            {"asset_type":"credit_alphanum4","balance":"10000.00"},
            {"asset_type":"native","balance":"23.0000001"}]}""")
        assertEquals(BigInteger("230000001"), AccountChainRpcSupport.stellarAmount(json, "G1"))
        assertFailsWith<IllegalStateException> { AccountChainRpcSupport.stellarAmount(json, "G2") }
        val native = json.getJSONArray("balances").getJSONObject(1)
        for (value in listOf("-1", "0.00000001", "1e9", "")) {
            native.put("balance", value)
            assertFailsWith<IllegalStateException> { AccountChainRpcSupport.stellarAmount(json, "G1") }
        }
    }

    @Test
    fun filecoinAndHederaUseExactBaseUnits() {
        val fil = JSONObject("""{"result":"50000000000000000001"}""")
        assertEquals(BigInteger("50000000000000000001"), AccountChainRpcSupport.filecoinAmount(fil))
        fil.put("error", JSONObject())
        assertFailsWith<IllegalStateException> { AccountChainRpcSupport.filecoinAmount(fil) }
        val hbar = JSONObject("""{"account":"0.0.7","balance":{"balance":4000000000000000001}}""")
        assertEquals(BigInteger("4000000000000000001"), AccountChainRpcSupport.hederaAmount(hbar, "0.0.7"))
        assertFailsWith<IllegalStateException> { AccountChainRpcSupport.hederaAmount(hbar, "0.0.8") }
        hbar.remove("balance")
        assertFailsWith<IllegalStateException> { AccountChainRpcSupport.hederaAmount(hbar, "0.0.7") }
    }

    @Test
    fun malformedAmountsAreUnknown() {
        for (raw in listOf("-1", "+2", "1e3", "９", "0".repeat(79))) {
            assertFailsWith<IllegalStateException> { AccountChainRpcSupport.parseAmount(raw) }
        }
    }
}
