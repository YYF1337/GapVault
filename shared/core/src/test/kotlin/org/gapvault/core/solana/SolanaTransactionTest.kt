package org.gapvault.core.solana

import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Ed25519Key
import org.gapvault.core.util.Base64Codec
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Solana legacy 转账向量取自 @solana/web3.js 1.98.0。 */
class SolanaTransactionTest {

    private val seed = ByteArray(32) { 0x22 }
    private val from = Ed25519Key.fromSeed(seed.copyOf()).use { Base58.encode(it.publicKey()) }
    private val to = Base58.encode(ByteArray(32) { 0x44 })
    private val blockhash = Base58.encode(ByteArray(32) { 0x33 })

    @Test
    fun `message matches reference implementation`() {
        val message = SolanaTransaction.buildMessage(from, to, 123_456_789, blockhash)
        assertEquals(
            "AQABA6CapfR6Z1mAL/lV+NwtKhSlyZ0jvpf4ZBJ/+Tg0VaTwREREREREREREREREREREREREREREREREREREREREREQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAADMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzAQICAAEMAgAAABXNWwcAAAAA",
            Base64Codec.encode(message)
        )
    }

    @Test
    fun `review exposes transfer fields`() {
        val message = SolanaTransaction.buildMessage(from, to, 123_456_789, blockhash)
        val review = SolanaTransaction.review(message)
        assertEquals(from, review.feePayer)
        assertEquals(to, review.to)
        assertEquals(123_456_789, review.lamports)
        assertEquals(blockhash, review.recentBlockhash)
        assertEquals(5_000, review.feeLamports)
    }

    @Test
    fun `signature matches reference implementation`() {
        val message = SolanaTransaction.buildMessage(from, to, 123_456_789, blockhash)
        assertEquals(
            "AVsK6cqnHH7BINiZFssY81S2RezbtxYGQiYZn+wFg7qYqW4TEpwHHUnwhSH72hb4ktRW1ZYMfzC3GDf2UcQOnQsBAAEDoJql9HpnWYAv+VX43C0qFKXJnSO+l/hkEn/5ODRVpPBERERERERERERERERERERERERERERERERERERERERERAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMzMBAgIAAQwCAAAAFc1bBwAAAAA=",
            SolanaTransaction.sign(message, seed.copyOf())
        )
    }

    @Test
    fun `transaction signature matches first signature`() {
        val message = SolanaTransaction.buildMessage(from, to, 123_456_789, blockhash)
        val expected = Ed25519Key.fromSeed(seed.copyOf()).use { Base58.encode(it.sign(message)) }
        assertEquals(expected, SolanaTransaction.transactionSignature(
            SolanaTransaction.sign(message, seed.copyOf())
        ))
    }

    @Test
    fun `non system instruction is rejected`() {
        val message = SolanaTransaction.buildMessage(from, to, 1_000, blockhash)
        val tampered = message.copyOf()
        val programIndex = message.size - 12 - 2 - 1 - 1 - 1
        tampered[programIndex] = 9
        assertFailsWith<IllegalArgumentException> { SolanaTransaction.review(tampered) }
    }

    @Test
    fun `zero and oversized amounts are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            SolanaTransaction.buildMessage(from, to, 0, blockhash)
        }
        assertFailsWith<IllegalArgumentException> {
            SolanaTransaction.buildMessage(from, to, Long.MAX_VALUE, blockhash)
        }
    }

    private val tokenProgram = Base58.encode(
        org.gapvault.core.chain.Base58.decode("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
    )
    private val stakeProgram = Base58.encode(
        org.gapvault.core.chain.Base58.decode("Stake11111111111111111111111111111111111111")
    )
    private val stakeAccount = Base58.encode(ByteArray(32) { 0x55 })
    private val validatorVote = Base58.encode(ByteArray(32) { 0x66 })
    private val configAccount = Base58.encode(ByteArray(32) { 0x77.toByte() })
    private val tokenSource = Base58.encode(ByteArray(32) { 0x88.toByte() })
    private val tokenDest = Base58.encode(ByteArray(32) { 0x99.toByte() })
    private val tokenMint = Base58.encode(ByteArray(32) { 0xaa.toByte() })

    /** 手工构造消息：header + keys + blockhash + instructions。 */
    private fun message(
        keys: List<String>,
        instructions: List<Triple<Int, List<Int>, ByteArray>>
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(1, 0, 1))
        writeShortVec(out, keys.size)
        keys.forEach { out.write(Base58.decode(it)) }
        out.write(Base58.decode(blockhash))
        writeShortVec(out, instructions.size)
        instructions.forEach { (program, accounts, data) ->
            out.write(program)
            writeShortVec(out, accounts.size)
            accounts.forEach { out.write(it) }
            writeShortVec(out, data.size)
            out.write(data)
        }
        return out.toByteArray()
    }

    private fun writeShortVec(out: java.io.ByteArrayOutputStream, value: Int) {
        var remaining = value
        while (remaining >= 0x80) {
            out.write((remaining and 0x7f) or 0x80)
            remaining = remaining ushr 7
        }
        out.write(remaining)
    }

    @Test
    fun `spl token transfer review`() {
        // keys: feePayer, source, dest, tokenProgram
        val keys = listOf(from, tokenSource, tokenDest, tokenProgram)
        val data = byteArrayOf(3, 1, 0, 0, 0, 0, 0, 0, 0) // transfer, amount=1 LE
        val message = message(keys, listOf(Triple(3, listOf(1, 2, 0), data)))
        val review = SolanaTransaction.review(message)
        assertEquals("spl_transfer", review.kind)
        assertEquals(tokenSource, review.source)
        assertEquals(tokenDest, review.destination)
        assertEquals(1L, review.tokenAmount)
    }

    @Test
    fun `spl token transfer checked review`() {
        // keys: feePayer, source, mint, dest, tokenProgram
        val keys = listOf(from, tokenSource, tokenMint, tokenDest, tokenProgram)
        val data = byteArrayOf(12, 2, 0, 0, 0, 0, 0, 0, 0, 6) // transferChecked amount=2 decimals=6
        val message = message(keys, listOf(Triple(4, listOf(1, 2, 3, 0), data)))
        val review = SolanaTransaction.review(message)
        assertEquals("spl_transfer_checked", review.kind)
        assertEquals(tokenMint, review.mint)
        assertEquals(2L, review.tokenAmount)
        assertEquals(6, review.decimals)
    }

    @Test
    fun `stake delegate review`() {
        // keys: feePayer(authority), stake, vote, config, stakeProgram
        val keys = listOf(from, stakeAccount, validatorVote, configAccount, stakeProgram)
        val message = message(keys, listOf(Triple(4, listOf(1, 2, 3, 0), byteArrayOf(2))))
        val review = SolanaTransaction.review(message)
        assertEquals("stake_delegate", review.kind)
        assertEquals(stakeAccount, review.stakeAccount)
        assertEquals(validatorVote, review.validator)
    }

    @Test
    fun `stake withdraw review`() {
        // keys: feePayer(authority), stake, withdrawTo, stakeProgram
        val keys = listOf(from, stakeAccount, to, stakeProgram)
        val data = byteArrayOf(4, 0x10, 0, 0, 0, 0, 0, 0, 0) // withdraw amount=16 LE
        val message = message(keys, listOf(Triple(3, listOf(1, 2, 0), data)))
        val review = SolanaTransaction.review(message)
        assertEquals("stake_withdraw", review.kind)
        assertEquals(stakeAccount, review.stakeAccount)
        assertEquals(to, review.withdrawTo)
    }

    /** 把 legacy 消息重组为 v0：加版本字节并在 blockhash 之后插入 lookup 段。 */
    private fun toVersioned(legacy: ByteArray, lookupCount: Int, lookupBytes: ByteArray = ByteArray(0)): ByteArray {
        val blockhashEnd = 3 + 1 + 3 * 32 + 32
        val out = java.io.ByteArrayOutputStream()
        out.write(0x80)
        out.write(legacy.copyOfRange(0, blockhashEnd))
        out.write(lookupCount)
        out.write(lookupBytes)
        out.write(legacy.copyOfRange(blockhashEnd, legacy.size))
        return out.toByteArray()
    }

    @Test
    fun `versioned v0 without lookups accepted`() {
        val legacy = SolanaTransaction.buildMessage(from, to, 1_000, blockhash)
        val review = SolanaTransaction.review(toVersioned(legacy, 0))
        assertEquals("system_transfer", review.kind)
        assertEquals(from, review.feePayer)
    }

    @Test
    fun `versioned with lookups rejected`() {
        val legacy = SolanaTransaction.buildMessage(from, to, 1_000, blockhash)
        val lookup = ByteArray(36)
        assertFailsWith<IllegalArgumentException> {
            SolanaTransaction.review(toVersioned(legacy, 1, lookup))
        }
    }

    @Test
    fun `associated token address is stable and 32 bytes`() {
        val ata = SolanaPda.associatedTokenAddress(from, tokenMint)
        assertEquals(32, org.gapvault.core.chain.Base58.decode(ata).size)
        assertEquals(ata, SolanaPda.associatedTokenAddress(from, tokenMint))
        // 不同 owner 或 mint 必须得到不同地址。
        assertTrue(ata != SolanaPda.associatedTokenAddress(to, tokenMint))
        assertTrue(ata != SolanaPda.associatedTokenAddress(from, tokenSource))
        assertTrue(!SolanaPda.isOnCurve(org.gapvault.core.chain.Base58.decode(ata)))
    }

    @Test
    fun `transfer checked with ata creation round trip`() {
        val message = SolanaTransaction.buildSplTransferCheckedMessage(
            owner = from,
            sourceTokenAccount = tokenSource,
            mint = tokenMint,
            destinationTokenAccount = tokenDest,
            amount = 42,
            decimals = 6,
            recentBlockhash = blockhash,
            createDestinationAta = true
        )
        val review = SolanaTransaction.review(message)
        assertEquals("spl_transfer_checked", review.kind)
        assertEquals(tokenMint, review.mint)
        assertEquals(42L, review.tokenAmount)
        assertEquals(6, review.decimals)
        val signed = SolanaTransaction.sign(message, seed.copyOf())
        SolanaTransaction.transactionSignature(signed)
    }

    @Test
    fun `stake account creation round trip`() {
        val seedText = "gv"
        val derived = SolanaTransaction.stakeAccountWithSeed(from, seedText)
        assertEquals(32, Base58.decode(derived).size)
        val message = SolanaTransaction.buildStakeCreateMessage(
            authority = from,
            seed = seedText,
            lamports = 10_000_000,
            recentBlockhash = blockhash
        )
        val review = SolanaTransaction.review(message)
        assertEquals("stake_create", review.kind)
        assertEquals(derived, review.stakeAccount)
        assertEquals(10_000_000L, review.lamports)
        val signed = SolanaTransaction.sign(message, seed.copyOf())
        SolanaTransaction.transactionSignature(signed)
    }

    @Test
    fun `foreign program rejected`() {
        // 用未支持程序（ATA 之外的伪程序地址）替换 program id
        val keys = listOf(from, tokenSource, tokenDest, Base58.encode(ByteArray(32) { 0x7f.toByte() }))
        val data = byteArrayOf(3) + ByteArray(8) { 0x01 }
        val message = message(keys, listOf(Triple(3, listOf(1, 2, 0), data)))
        assertFailsWith<IllegalArgumentException> { SolanaTransaction.review(message) }
    }

    @Test
    fun `spl transfer builder round trip`() {
        val message = SolanaTransaction.buildSplTransferMessage(
            owner = from,
            sourceTokenAccount = tokenSource,
            destinationTokenAccount = tokenDest,
            amount = 5_000,
            recentBlockhash = blockhash
        )
        val review = SolanaTransaction.review(message)
        assertEquals("spl_transfer", review.kind)
        assertEquals(tokenSource, review.source)
        assertEquals(tokenDest, review.destination)
        assertEquals(5_000L, review.tokenAmount)
        val signed = SolanaTransaction.sign(message, seed.copyOf())
        SolanaTransaction.transactionSignature(signed)
    }

    @Test
    fun `stake builder round trip`() {
        val delegate = SolanaTransaction.review(
            SolanaTransaction.buildStakeDelegateMessage(
                authority = from,
                stakeAccount = stakeAccount,
                validatorVoteAccount = validatorVote,
                recentBlockhash = blockhash
            )
        )
        assertEquals("stake_delegate", delegate.kind)
        assertEquals(validatorVote, delegate.validator)

        val withdraw = SolanaTransaction.review(
            SolanaTransaction.buildStakeWithdrawMessage(
                authority = from,
                stakeAccount = stakeAccount,
                withdrawTo = to,
                lamports = 7_000,
                recentBlockhash = blockhash
            )
        )
        assertEquals("stake_withdraw", withdraw.kind)
        assertEquals(to, withdraw.withdrawTo)
        assertEquals(7_000L, withdraw.lamports)

        val deactivate = SolanaTransaction.review(
            SolanaTransaction.buildStakeDeactivateMessage(
                authority = from,
                stakeAccount = stakeAccount,
                recentBlockhash = blockhash
            )
        )
        assertEquals("stake_deactivate", deactivate.kind)
    }
}
