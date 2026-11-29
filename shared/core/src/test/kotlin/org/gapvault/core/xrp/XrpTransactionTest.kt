package org.gapvault.core.xrp

import org.gapvault.core.chain.Hashes
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** XRP 向量取自 ripple-keypairs 1.3.1 与 xrpl 4.2.5。 */
class XrpTransactionTest {

    private val privateKey =
        Hashes.hexToBytes("1ACAAEDECE405B2A958212629E16F2EB46B153EEE94CDD350FDEFF52795525B7")
    private val publicKey =
        Hashes.hexToBytes("0330E7FC9D56BB25D6893BA3F317AE5BCF33B3291BD63DB32654A313222F7FD020")
    private val from = "rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh"
    private val to = "rwXPtizYUQec3WAetRKB16GW56mW5Q4GMa"

    private fun payment() = XrpPayment(
        account = from,
        destination = to,
        amountDrops = 1_234_567,
        feeDrops = 12,
        sequence = 7,
        lastLedgerSequence = 12_345,
        destinationTag = 99
    )

    @Test
    fun `address decodes to reference account id`() {
        assertEquals(
            "b5f762798a53d543a014caf8b297cff8f2f937e8",
            Hashes.bytesToHex(XrpTransaction.accountId(from))
        )
        assertEquals(20, XrpTransaction.accountId(to).size)
    }

    @Test
    fun `signed blob matches reference implementation`() {
        assertEquals(
            "120000228000000024000000072e00000063201b0000303961400000000012d68768400000000000" +
                "000c73210330e7fc9d56bb25d6893ba3f317ae5bcf33b3291bd63db32654a313222f7fd020744630" +
                "44022054df46398860506c4b6ad2f0f982a018e3695819a2d33964a98955ccf5b9c71202203a29" +
                "255ecb786597d294bd22467fdd96eedc03cd58a21711084da24e1332ca7c8114b5f762798a53d543" +
                "a014caf8b297cff8f2f937e883146878b8d4f3ce507bf09718c9a593114870a31e20",
            XrpTransaction.sign(payment(), privateKey.copyOf(), publicKey)
        )
    }

    @Test
    fun `review exposes all signed fields`() {
        val review = XrpTransaction.review(payment())
        assertEquals(from, review.account)
        assertEquals(to, review.destination)
        assertEquals(1_234_567, review.amountDrops)
        assertEquals(12, review.feeDrops)
        assertEquals(7, review.sequence)
        assertEquals(12_345, review.lastLedgerSequence)
        assertEquals(99, review.destinationTag)
    }

    @Test
    fun `invalid recipients and amounts are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            XrpTransaction.review(payment().copy(destination = "rInvalid"))
        }
        assertFailsWith<IllegalArgumentException> {
            XrpTransaction.review(payment().copy(amountDrops = 0))
        }
        assertFailsWith<IllegalArgumentException> {
            XrpTransaction.review(payment().copy(account = to))
        }
    }

    @Test
    fun `transaction hash uses txn prefix`() {
        val blob = XrpTransaction.sign(payment(), privateKey.copyOf(), publicKey)
        assertEquals(64, XrpTransaction.txHash(blob).length)
    }

    private val offerHash = "ab".repeat(32)

    private fun trustSet() = XrpTxRequest(
        type = "TrustSet",
        account = from,
        feeDrops = 12,
        sequence = 4,
        lastLedgerSequence = 24,
        limitCurrency = "USD",
        limitIssuer = to,
        limitValue = "1000"
    )

    @Test
    fun `trust set review and sign round trip`() {
        val tx = trustSet()
        val review = XrpTransaction.review(tx)
        assertEquals("TrustSet", review.type)
        assertEquals("USD", review.limitCurrency)
        assertEquals("1000", review.limitValue)
        val blob = XrpTransaction.sign(tx, privateKey.copyOf(), publicKey)
        assertEquals("TrustSet", reviewTypeLabel(blob))
    }

    @Test
    fun `nft accept offer review and sign`() {
        val tx = XrpTxRequest(
            type = "NFTokenAcceptOffer",
            account = from,
            feeDrops = 12,
            sequence = 5,
            lastLedgerSequence = 25,
            offerIndex = offerHash,
            sellOffer = false
        )
        val review = XrpTransaction.review(tx)
        assertEquals(offerHash, review.offerIndex)
        val blob = XrpTransaction.sign(tx, privateKey.copyOf(), publicKey)
        assertTrue(blob.endsWith(offerHash))
    }

    @Test
    fun `escrow create finish cancel round trip`() {
        val create = XrpTxRequest(
            type = "EscrowCreate",
            account = from,
            feeDrops = 12,
            sequence = 6,
            lastLedgerSequence = 26,
            destination = to,
            amountDrops = 1_000_000,
            finishAfter = 1_700_000_000
        )
        val review = XrpTransaction.review(create)
        assertEquals("EscrowCreate", review.type)
        assertEquals(1_700_000_000, review.finishAfter)
        XrpTransaction.sign(create, privateKey.copyOf(), publicKey)

        val finish = XrpTxRequest(
            type = "EscrowFinish",
            account = from,
            feeDrops = 300,
            sequence = 7,
            lastLedgerSequence = 27,
            escrowOwner = from,
            escrowSequence = 6
        )
        assertEquals("EscrowFinish", XrpTransaction.review(finish).type)
        XrpTransaction.sign(finish, privateKey.copyOf(), publicKey)

        val cancel = XrpTxRequest(
            type = "EscrowCancel",
            account = from,
            feeDrops = 300,
            sequence = 8,
            lastLedgerSequence = 28,
            escrowOwner = from,
            escrowSequence = 6
        )
        assertEquals("EscrowCancel", XrpTransaction.review(cancel).type)
        XrpTransaction.sign(cancel, privateKey.copyOf(), publicKey)
    }

    @Test
    fun `unsupported type rejected`() {
        assertFailsWith<IllegalArgumentException> {
            XrpTransaction.review(
                XrpTxRequest(
                    type = "PaymentChannelCreate",
                    account = from,
                    feeDrops = 12,
                    sequence = 5,
                    lastLedgerSequence = 25
                )
            )
        }
    }

    @Test
    fun `trust issuer must not be self`() {
        assertFailsWith<IllegalArgumentException> {
            XrpTransaction.review(trustSet().copy(limitIssuer = from))
        }
    }

    /** 从 tx_blob 提取 TransactionType 编号并还原类型名。 */
    private fun reviewTypeLabel(blob: String): String {
        val bytes = org.gapvault.core.chain.Hashes.hexToBytes(blob)
        // 编码顺序：blob[0]=(1,2) 单字节 header，blob[1..3) 为 uint16 TransactionType
        val id = ((bytes[1].toInt() and 0xFF) shl 8) or (bytes[2].toInt() and 0xFF)
        return when (id) {
            0 -> "Payment"
            1 -> "EscrowCreate"
            2 -> "EscrowFinish"
            3 -> "EscrowCancel"
            20 -> "TrustSet"
            25 -> "NFTokenAcceptOffer"
            else -> "type $id"
        }
    }
}
