package org.gapvault.view.dapp

import org.gapvault.core.chain.Chain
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
        assertEquals(setOf(Chain.NEAR, Chain.SUI, Chain.APTOS), AccountChainRpcSupport.chains)
    }
}
