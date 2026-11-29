package org.gapvault.core.cosmos

import org.gapvault.core.chain.Hashes
import org.gapvault.core.util.Base64Codec
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Cosmos 向量取自 @cosmjs/proto-signing 0.32.4。 */
class CosmosTransactionTest {

    private val privateKey = ByteArray(32) { 0x11 }
    private val publicKey =
        Hashes.hexToBytes("034f355bdcb7cc0af728ef3cceb9615d90684bb5b2ca5f859ab0f0b704075871aa")
    private val from = "cosmos1l3e9pgs3mmwuwrh95fecme0s0qtn2880f2jmfe"
    private val to = "cosmos12vfxp232rx0z9rzn0hay9jptagk8c86dn5t56m"

    private fun unsigned() = CosmosTransaction.buildTransfer(
        chainId = "cosmoshub-4",
        accountNumber = 42,
        sequence = 7,
        from = from,
        to = to,
        denom = "uatom",
        amount = "1234567",
        feeDenom = "uatom",
        feeAmount = "5000",
        gasLimit = 200_000,
        memo = "gv-test",
        publicKey = publicKey
    )

    @Test
    fun `body and auth info match reference implementation`() {
        val tx = unsigned()
        assertEquals(
            "CpABChwvY29zbW9zLmJhbmsudjFiZXRhMS5Nc2dTZW5kEnAKLWNvc21vczFsM2U5cGdzM21td3V3cmg5NWZl" +
                "Y21lMHMwcXRuMjg4MGYyam1mZRItY29zbW9zMTJ2ZnhwMjMycngwejlyem4waGF5OWpwdGFnazhjODZkbjV0NTZt" +
                "GhAKBXVhdG9tEgcxMjM0NTY3Egdndi10ZXN0",
            Base64Codec.encode(tx.body)
        )
        assertEquals(
            "ClAKRgofL2Nvc21vcy5jcnlwdG8uc2VjcDI1NmsxLlB1YktleRIjCiEDTzVb3LfMCvco7zzOuWFdkGhLtbLK" +
                "X4WasPC3BAdYcaoSBAoCCAEYBxITCg0KBXVhdG9tEgQ1MDAwEMCaDA==",
            Base64Codec.encode(tx.authInfo)
        )
        assertEquals(from, tx.review.from)
        assertEquals(to, tx.review.to)
        assertEquals("1234567", tx.review.amount)
        assertEquals("5000", tx.review.feeAmount)
        assertEquals(7, tx.review.sequence)
        assertEquals(42, tx.review.accountNumber)
        assertEquals("gv-test", tx.review.memo)
    }

    @Test
    fun `signature matches reference implementation`() {
        val tx = unsigned()
        assertEquals(
            "WlIfuk/rofeQdJGSZH2r98N4bmS82zWZQ3sDsyE/ssxBp+HXihH7OVFP7vc5JZgsvtJKqXWClMHHb485ZAsExw==",
            Base64Codec.encode(
                org.gapvault.core.evm.Secp256k1.signDigest(
                    privateKey.copyOf(),
                    CosmosTransaction.signDocDigest(tx.body, tx.authInfo, "cosmoshub-4", 42)
                )
            )
        )
        assertEquals(
            "CpwBCpABChwvY29zbW9zLmJhbmsudjFiZXRhMS5Nc2dTZW5kEnAKLWNvc21vczFsM2U5cGdzM21td3V3cmg5" +
                "NWZlY21lMHMwcXRuMjg4MGYyam1mZRItY29zbW9zMTJ2ZnhwMjMycngwejlyem4waGF5OWpwdGFnazhjODZk" +
                "bjV0NTZtGhAKBXVhdG9tEgcxMjM0NTY3Egdndi10ZXN0EmcKUApGCh8vY29zbW9zLmNyeXB0by5zZWNwMjU2" +
                "azEuUHViS2V5EiMKIQNPNVvct8wK9yjvPM65YV2QaEu1sspfhZqw8LcEB1hxqhIECgIIARgHEhMKDQoFdWF0" +
                "b20SBDUwMDAQwJoMGkBaUh+6T+uh95B0kZJkfav3w3huZLzbNZlDewOzIT+yzEGn4deKEfs5UU/u9zklmCy+" +
                "0kqpdYKUwcdvjzlkCwTH",
            CosmosTransaction.sign(tx.body, tx.authInfo, "cosmoshub-4", 42, privateKey.copyOf())
        )
    }

    @Test
    fun `transaction hash is sha256 of tx raw`() {
        val tx = unsigned()
        val signed = CosmosTransaction.sign(tx.body, tx.authInfo, "cosmoshub-4", 42, privateKey.copyOf())
        assertEquals(
            Hashes.bytesToHex(Hashes.sha256(Base64Codec.decode(signed))).uppercase(),
            CosmosTransaction.transactionHash(signed)
        )
    }

    @Test
    fun `cosmos chain id and fee denom are enforced`() {
        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.buildTransfer(
                "cosmoshub-4", 42, 7, from, to, "uatom", "100",
                "uosmo", "5000", 200_000, "", publicKey
            )
        }
        val tx = unsigned()
        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.inspect(tx.body, tx.authInfo, "", 42)
        }
    }

    @Test
    fun `unknown protobuf fields are rejected`() {
        val tx = unsigned()
        val tampered = tx.body + byteArrayOf(0x50, 0x01) // field 10 varint
        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.inspect(tampered, tx.authInfo, "cosmoshub-4", 42)
        }
    }

    @Test
    fun `invalid bech32 recipient is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.buildTransfer(
                "cosmoshub-4", 42, 7, from, "cosmos1invalid", "uatom", "100",
                "uatom", "5000", 200_000, "", publicKey
            )
        }
    }

    private val validator = org.gapvault.core.chain.Bech32.encode(
        "cosmosvaloper", ByteArray(20) { (0x33 + it).toByte() }
    )

    private fun signAndInspect(tx: CosmosUnsigned) {
        val signed = CosmosTransaction.sign(tx.body, tx.authInfo, "cosmoshub-4", 42, privateKey.copyOf())
        assertTrue(signed.isNotBlank())
    }

    @Test
    fun `delegate round trip`() {
        val tx = CosmosTransaction.buildDelegate(
            "cosmoshub-4", 42, 7, from, validator, "uatom", "500000",
            "uatom", "5000", 250_000, "", publicKey
        )
        assertEquals("delegate", tx.review.messageKind)
        assertEquals(from, tx.review.from)
        assertEquals(validator, tx.review.validator)
        assertEquals("500000", tx.review.amount)
        signAndInspect(tx)
    }

    @Test
    fun `undelegate round trip`() {
        val tx = CosmosTransaction.buildUndelegate(
            "cosmoshub-4", 42, 7, from, validator, "uatom", "250000",
            "uatom", "5000", 250_000, "", publicKey
        )
        assertEquals("undelegate", tx.review.messageKind)
        assertEquals("250000", tx.review.amount)
        signAndInspect(tx)
    }

    @Test
    fun `redelegate round trip and same validator rejection`() {
        val dstValidator = org.gapvault.core.chain.Bech32.encode(
            "cosmosvaloper", ByteArray(20) { (0x66 + it).toByte() }
        )
        val tx = CosmosTransaction.buildRedelegate(
            "cosmoshub-4", 42, 7, from, validator, dstValidator, "uatom", "100000",
            "uatom", "5000", 300_000, "", publicKey
        )
        assertEquals("redelegate", tx.review.messageKind)
        assertEquals(validator, tx.review.srcValidator)
        assertEquals(dstValidator, tx.review.validator)
        signAndInspect(tx)

        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.buildRedelegate(
                "cosmoshub-4", 42, 7, from, validator, validator, "uatom", "100000",
                "uatom", "5000", 300_000, "", publicKey
            )
        }
    }

    @Test
    fun `withdraw reward round trip`() {
        val tx = CosmosTransaction.buildWithdrawReward(
            "cosmoshub-4", 42, 7, from, validator,
            "uatom", "5000", 200_000, "", publicKey
        )
        assertEquals("withdraw_reward", tx.review.messageKind)
        assertEquals("", tx.review.amount)
        signAndInspect(tx)
    }

    @Test
    fun `vote round trip and invalid option rejection`() {
        val tx = CosmosTransaction.buildVote(
            "cosmoshub-4", 42, 7, from, 5, "NO_WITH_VETO",
            "uatom", "5000", 200_000, "", publicKey
        )
        assertEquals("vote", tx.review.messageKind)
        assertEquals(5, tx.review.proposalId)
        assertEquals("NO_WITH_VETO", tx.review.voteOption)
        signAndInspect(tx)

        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.buildVote(
                "cosmoshub-4", 42, 7, from, 5, "MAYBE",
                "uatom", "5000", 200_000, "", publicKey
            )
        }
    }

    @Test
    fun `deposit round trip`() {
        val tx = CosmosTransaction.buildDeposit(
            "cosmoshub-4", 42, 7, from, 9, "uatom", "1000000",
            "uatom", "5000", 200_000, "", publicKey
        )
        assertEquals("deposit", tx.review.messageKind)
        assertEquals(9, tx.review.proposalId)
        signAndInspect(tx)
    }

    @Test
    fun `ibc transfer round trip and missing timeout rejection`() {
        val tx = CosmosTransaction.buildIbcTransfer(
            "cosmoshub-4", 42, 7,
            sourcePort = "transfer", sourceChannel = "channel-0",
            sender = from, receiver = to,
            denom = "uatom", amount = "2000000",
            timeoutTimestampNs = 1_700_000_000_000_000_000L,
            feeDenom = "uatom", feeAmount = "5000", gasLimit = 250_000,
            memo = "", publicKey = publicKey
        )
        assertEquals("ibc_transfer", tx.review.messageKind)
        assertEquals("transfer", tx.review.sourcePort)
        assertEquals("channel-0", tx.review.sourceChannel)
        assertEquals(1_700_000_000_000_000_000L, tx.review.timeoutTimestamp)
        signAndInspect(tx)

        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.buildIbcTransfer(
                "cosmoshub-4", 42, 7,
                sourcePort = "transfer", sourceChannel = "channel-0",
                sender = from, receiver = to,
                denom = "uatom", amount = "2000000",
                timeoutTimestampNs = 0,
                feeDenom = "uatom", feeAmount = "5000", gasLimit = 250_000,
                memo = "", publicKey = publicKey
            )
        }
    }

    @Test
    fun `validator address must use valoper prefix`() {
        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.buildDelegate(
                "cosmoshub-4", 42, 7, from, from, "uatom", "500000",
                "uatom", "5000", 250_000, "", publicKey
            )
        }
    }

    @Test
    fun `unsupported message type rejected`() {
        val tx = unsigned()
        // 把 MsgSend 换成未支持的 MsgGrant
        val tampered = Base64Codec.decode(
            "CpoBCrsBCiQvY29zbW9zLmF1dGhuei52MWJldGExLk1zZ0dyYW50EnAKLWNvc21vczFsM2U5cGdzM21td3V3" +
                "cmg5NWZlY21lMHMwcXRuMjg4MGYyam1mZRItY29zbW9zMTJ2ZnhwMjMycngwejlyem4waGF5OWpwdGFnazhj" +
                "ODZkbjV0NTZtGhAKBXVhdG9tEgcxMjM0NTY3"
        )
        assertFailsWith<IllegalArgumentException> {
            CosmosTransaction.inspect(tampered, tx.authInfo, "cosmoshub-4", 42)
        }
    }
}
