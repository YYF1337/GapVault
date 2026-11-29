package org.gapvault.core.utxo

import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1Sequence
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import org.bouncycastle.crypto.signers.ECDSASigner
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.chain.Hashes
import org.gapvault.core.evm.Secp256k1
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class UtxoTransactionTest {

    private val keyOne = ByteArray(32).also { it[31] = 1 }
    private val keyTwo = ByteArray(32).also { it[31] = 2 }
    private val pubOne = Secp256k1.compressedPublicKey(keyOne)
    private val pubTwo = Secp256k1.compressedPublicKey(keyTwo)

    @Test
    fun `地址脚本类型与长度`() {
        val ltc = ChainAddresses.litecoinP2wpkh(pubOne)
        assertEquals(UtxoScriptType.P2WPKH, UtxoAddress.scriptType(Chain.LTC, ltc))
        assertEquals(22, UtxoAddress.scriptPubKey(Chain.LTC, ltc).size)

        val doge = ChainAddresses.dogecoinP2pkh(pubOne)
        assertEquals(UtxoScriptType.P2PKH, UtxoAddress.scriptType(Chain.DOGE, doge))
        assertEquals(25, UtxoAddress.scriptPubKey(Chain.DOGE, doge).size)

        val bch = ChainAddresses.bitcoinCashCashaddr(pubOne)
        assertEquals(UtxoScriptType.P2PKH, UtxoAddress.scriptType(Chain.BCH, bch))
        assertEquals(25, UtxoAddress.scriptPubKey(Chain.BCH, bch).size)

        val zec = ChainAddresses.zcashTransparentP2pkh(pubOne)
        assertEquals(UtxoScriptType.P2PKH, UtxoAddress.scriptType(Chain.ZEC, zec))
        assertEquals(25, UtxoAddress.scriptPubKey(Chain.ZEC, zec).size)
    }

    @Test
    fun `LTC P2WPKH 签名产生隔离见证交易`() {
        val plan = UtxoPlan(
            chain = Chain.LTC,
            inputs = listOf(
                UtxoInput("11".repeat(32), 0, 100_000, ChainAddresses.litecoinP2wpkh(pubOne))
            ),
            outputs = listOf(
                UtxoOutput(ChainAddresses.litecoinP2wpkh(pubTwo), 90_000)
            )
        )
        val signed = UtxoTransaction.sign(plan, keyOne, pubOne)
        assertEquals(64, signed.txid.length)
        assertEquals(10_000, signed.feeSat)
        assertEquals("02000000", signed.rawTx.take(8))
        assertEquals("0001", signed.rawTx.substring(8, 12))
    }

    @Test
    fun `DOGE P2PKH 签名产生传统交易`() {
        val plan = UtxoPlan(
            chain = Chain.DOGE,
            inputs = listOf(
                UtxoInput("22".repeat(32), 1, 200_000, ChainAddresses.dogecoinP2pkh(pubOne))
            ),
            outputs = listOf(
                UtxoOutput(ChainAddresses.dogecoinP2pkh(pubTwo), 190_000)
            )
        )
        val signed = UtxoTransaction.sign(plan, keyOne, pubOne)
        assertEquals(64, signed.txid.length)
        assertEquals("02000000", signed.rawTx.take(8))
        assertTrue(!signed.rawTx.startsWith("020000000001"))
    }

    @Test
    fun `BCH P2PKH 签名产生 forkid 交易`() {
        val plan = UtxoPlan(
            chain = Chain.BCH,
            inputs = listOf(
                UtxoInput("33".repeat(32), 0, 100_000, ChainAddresses.bitcoinCashCashaddr(pubOne))
            ),
            outputs = listOf(
                UtxoOutput(ChainAddresses.bitcoinCashCashaddr(pubTwo), 90_000)
            )
        )
        val signed = UtxoTransaction.sign(plan, keyOne, pubOne)
        assertEquals(64, signed.txid.length)
        assertEquals("02000000", signed.rawTx.take(8))
    }

    @Test
    fun `ZEC ZIP244 主网交易摘要与签名校验`() {
        val pub = Hashes.hexToBytes(
            "0209330f3dfdf43da8f2cb49c120f11988cbc3d129edf1340fcb317dcdcc000939"
        )
        val address = ChainAddresses.zcashTransparentP2pkh(pub)
        assertEquals("t1e6yxYN6uiQ5AviRvjYswaHASjHL89BxQX", address)
        val plan = UtxoPlan(
            chain = Chain.ZEC,
            inputs = listOf(
                UtxoInput(
                    txid = "8d35b5a86f3da1334a2ee290f8e54449b1a7b4674579b98b53f67d61951ffa9e",
                    vout = 601,
                    valueSat = 5_528_134,
                    address = address
                )
            ),
            outputs = listOf(
                UtxoOutput("t1UnhitEjQ1GiygeiX5kFXj5udjE7ajKFJA", 1_000_000),
                UtxoOutput(address, 4_518_134)
            )
        )
        assertEquals(
            "04d59658eb7d4587a80b6bc69b3cd9c8c18b34a79fb0ad981aa98af68b8efe46",
            ZcashTransaction.transactionId(plan)
        )
        val digest = ZcashTransaction.signatureHash(plan, 0)
        assertEquals(
            "80cf382920df6d8c86e3a23a6041446ed8867206933a2d8866444038584a8082",
            Hashes.bytesToHex(digest)
        )
        val signature = Hashes.hexToBytes(
            "304502210091e0f266014f6ec2e4544fe89759be9a2178d04b3acea65187fd576a2ba1904a" +
                "0220036440cae58df7cbeae0f8bbeb02729b2ae1efb378a3e9acc175f667b345c511"
        )
        assertTrue(verifySignature(pub, digest, signature))
    }

    @Test
    fun `ZEC P2PKH 签名产生 v5 交易`() {
        val address = ChainAddresses.zcashTransparentP2pkh(pubOne)
        val plan = UtxoPlan(
            chain = Chain.ZEC,
            inputs = listOf(
                UtxoInput("88".repeat(32), 3, 200_000, address)
            ),
            outputs = listOf(
                UtxoOutput(ChainAddresses.zcashTransparentP2pkh(pubTwo), 189_000)
            )
        )
        val signed = UtxoTransaction.sign(plan, keyOne, pubOne)
        assertEquals("050000800a27a726d90a1977", signed.rawTx.take(24))
        assertTrue(signed.rawTx.endsWith("000000"))
        assertEquals(11_000, signed.feeSat)
        assertEquals(ZcashTransaction.transactionId(plan), signed.txid)

        val raw = Hashes.hexToBytes(signed.rawTx)
        var offset = 20 + 1 + 36
        val scriptLength = raw[offset].toInt() and 0xff
        offset += 1
        val scriptSig = raw.copyOfRange(offset, offset + scriptLength)
        val signatureLength = scriptSig[0].toInt() and 0xff
        val signatureWithType = scriptSig.copyOfRange(1, 1 + signatureLength)
        val publicKeyLength = scriptSig[1 + signatureLength].toInt() and 0xff
        val embeddedPublicKey = scriptSig.copyOfRange(
            2 + signatureLength,
            2 + signatureLength + publicKeyLength
        )
        assertTrue(embeddedPublicKey.contentEquals(pubOne))
        assertEquals(0x01, signatureWithType.last().toInt())
        assertTrue(
            verifySignature(
                pubOne,
                ZcashTransaction.signatureHash(plan, 0),
                signatureWithType.copyOfRange(0, signatureWithType.size - 1)
            )
        )
    }

    @Test
    fun `手续费为负时拒绝`() {
        assertFailsWith<IllegalArgumentException> {
            UtxoPlan(
                chain = Chain.DOGE,
                inputs = listOf(
                    UtxoInput("44".repeat(32), 0, 10_000, ChainAddresses.dogecoinP2pkh(pubOne))
                ),
                outputs = listOf(
                    UtxoOutput(ChainAddresses.dogecoinP2pkh(pubTwo), 20_000)
                )
            )
        }
    }

    @Test
    fun `输入地址与私钥不匹配时拒绝`() {
        val plan = UtxoPlan(
            chain = Chain.DOGE,
            inputs = listOf(
                UtxoInput("55".repeat(32), 0, 100_000, ChainAddresses.dogecoinP2pkh(pubTwo))
            ),
            outputs = listOf(
                UtxoOutput(ChainAddresses.dogecoinP2pkh(pubOne), 90_000)
            )
        )
        assertFailsWith<IllegalArgumentException> {
            UtxoTransaction.sign(plan, keyOne, pubOne)
        }
    }

    @Test
    fun `重复输入被拒绝`() {
        val address = ChainAddresses.dogecoinP2pkh(pubOne)
        assertFailsWith<IllegalArgumentException> {
            UtxoPlan(
                chain = Chain.DOGE,
                inputs = listOf(
                    UtxoInput("66".repeat(32), 0, 100_000, address),
                    UtxoInput("66".repeat(32), 0, 100_000, address)
                ),
                outputs = listOf(UtxoOutput(address, 190_000))
            )
        }
    }

    @Test
    fun `txid 与序列化结果稳定`() {
        val plan = UtxoPlan(
            chain = Chain.DOGE,
            inputs = listOf(
                UtxoInput("77".repeat(32), 0, 100_000, ChainAddresses.dogecoinP2pkh(pubOne))
            ),
            outputs = listOf(
                UtxoOutput(ChainAddresses.dogecoinP2pkh(pubTwo), 90_000)
            )
        )
        val first = UtxoTransaction.sign(plan, keyOne, pubOne)
        val second = UtxoTransaction.sign(plan, keyOne, pubOne)
        assertEquals(first.rawTx, second.rawTx)
        assertEquals(first.txid, second.txid)
        assertEquals(first.txid, Hashes.bytesToHex(
            Hashes.doubleSha256(Hashes.hexToBytes(first.rawTx)).reversedArray()
        ))
    }

    private fun verifySignature(
        publicKey: ByteArray,
        digest: ByteArray,
        derSignature: ByteArray
    ): Boolean {
        val signer = ECDSASigner()
        signer.init(
            false,
            ECPublicKeyParameters(Secp256k1.curve.decodePoint(publicKey), Secp256k1.domain)
        )
        val sequence = ASN1Sequence.getInstance(derSignature)
        val r = (sequence.getObjectAt(0) as ASN1Integer).value
        val s = (sequence.getObjectAt(1) as ASN1Integer).value
        return signer.verifySignature(digest, r, s)
    }
}
