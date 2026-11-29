package org.gapvault.core.dapp

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** EVM 调用解码向量：选择器与 ABI 布局取自 ERC-20Votes / Governor / Safe 标准。 */
class EvmCallTest {

    private val token = "0x" + "11".repeat(20)
    private val spender = "0x" + "22".repeat(20)
    private val recipient = "0x" + "33".repeat(20)

    private fun call(selector: String, words: List<String>): ByteArray {
        val head = if (selector.startsWith("0x")) {
            Eip155.hexToBytes(selector)
        } else {
            org.gapvault.core.evm.Keccak.keccak256(selector.toByteArray(Charsets.US_ASCII))
                .copyOfRange(0, 4)
        }
        val body = words.map { word -> ByteArray(32).also { wordHex(it, word) } }
        return head + body.fold(ByteArray(0)) { acc, bytes -> acc + bytes }
    }

    private fun selectorOf(signature: String): String =
        "0x" + Eip155.bytesToHex(
            org.gapvault.core.evm.Keccak.keccak256(signature.toByteArray(Charsets.US_ASCII))
                .copyOfRange(0, 4)
        )

    private fun wordHex(out: ByteArray, hex: String) {
        val bytes = Eip155.hexToBytes(hex)
        bytes.copyInto(out, 32 - bytes.size)
    }

    private fun amountWord(value: Long): String =
        value.toString(16).padStart(64, '0')

    @Test
    fun `decode standard erc20 transfer`() {
        val data = call(
            "transfer(address,uint256)",
            listOf("000000000000000000000000" + recipient.substring(2), amountWord(123))
        )
        val decoded = EvmCall.decode(data)
        val transfer = decoded as EvmCall.Transfer
        assertEquals(recipient, transfer.recipient)
        assertEquals(123L, transfer.amount.toLong())
    }

    @Test
    fun `decode delegate`() {
        val data = call(
            "delegate(address)",
            listOf("000000000000000000000000" + spender.substring(2))
        )
        val decoded = EvmCall.decode(data)
        assertEquals(spender, (decoded as EvmCall.Delegate).delegatee)
    }

    @Test
    fun `decode governor vote`() {
        val data = call(
            selectorOf("castVote(uint256,uint8)"),
            listOf(amountWord(7), "00".repeat(31) + "01")
        )
        val decoded = EvmCall.decode(data)
        val vote = decoded as EvmCall.GovernorVote
        assertEquals(7L, vote.proposalId.toLong())
        assertEquals(1, vote.support)
    }

    @Test
    fun `decode safe exec with delegatecall flag`() {
        val data = call(
            "execTransaction(address,uint256,bytes,uint8,uint256,uint256,uint256,address,address,bytes)",
            listOf(
                "000000000000000000000000" + recipient.substring(2),
                amountWord(1_000),
                "00000000000000000000000000000000000000000000000000000000000000a0",
                "01" + "00".repeat(31),
                amountWord(0), amountWord(0), amountWord(0),
                "000000000000000000000000" + spender.substring(2),
                "000000000000000000000000" + token.substring(2),
                "00000000000000000000000000000000000000000000000000000000000000e0"
            )
        )
        val decoded = EvmCall.decode(data)
        val exec = decoded as EvmCall.SafeExec
        assertEquals(recipient, exec.to)
        assertEquals(1_000L, exec.valueWei.toLong())
        assertTrue(exec.delegateCall)
    }

    @Test
    fun `decode handle ops`() {
        val data = call(
            selectorOf("handleOps((address,uint256,bytes,bytes,uint256,uint256,uint256,uint256,uint256,bytes,bytes)[],address)"),
            listOf(
                "0000000000000000000000000000000000000000000000000000000000000040",
                "000000000000000000000000" + spender.substring(2)
            )
        )
        val decoded = EvmCall.decode(data)
        val ops = decoded as EvmCall.HandleOps
        assertEquals(spender, ops.beneficiary)
    }

    @Test
    fun `decode permit2 marker`() {
        val data = call(selectorOf("permit((address,uint160,uint48,uint48,address)[],bytes)"), listOf())
        assertTrue(EvmCall.decode(data) is EvmCall.Permit2Permit)
    }

    @Test
    fun `unknown selector marked`() {
        val data = call("mintNFT(address,uint256)", listOf(
            "000000000000000000000000" + recipient.substring(2), amountWord(1)
        ))
        assertTrue(EvmCall.decode(data) is EvmCall.Unknown)
    }
}
