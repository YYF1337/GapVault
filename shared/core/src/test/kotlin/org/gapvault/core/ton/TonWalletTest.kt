package org.gapvault.core.ton

import org.gapvault.core.chain.Hashes
import org.gapvault.core.util.Base64Codec
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** TON 向量取自 @ton/ton 15.0.0 与官方 V4R2 代码。 */
class TonWalletTest {

    private val seed = ByteArray(32) { 0x22 }
    private val publicKey =
        Hashes.hexToBytes("a09aa5f47a6759802ff955f8dc2d2a14a5c99d23be97f864127ff9383455a4f0")
    private val address = "UQAUGur5EsUnRjaGADHOuNpsaTgto82lGpzbfyLm11ymwHON"
    private val referenceTransferBoc =
        "te6cckEBAgEAhwABnP60xbfb2H2DMVvT0kVQ2EiYZpmFoBctgutQzZ2D5s23bYWH46csMFhUM1NilVij14jk" +
            "SH+zOYj5fe1iNk4uFQgpqaMX/////wAAAAAAAQEAaGIACg11fIlik6MbQwAY51xtNjScFtHm0o1Obb+Rc2uu" +
            "U2AgL68IAAAAAAAAAAAAAAAAAAAIYnNU"

    @Test
    fun `code cell hash matches official v4r2`() {
        val code = TonCell.fromBoc(Base64Codec.decode(CODE_BOC))
        assertEquals(
            "feb5ff6820e2ff0d9483e7e0d62c817d846789fb4ae580c878866d959dabd5c0",
            Hashes.bytesToHex(code.hash())
        )
        assertEquals(
            "feb5ff6820e2ff0d9483e7e0d62c817d846789fb4ae580c878866d959dabd5c0",
            Hashes.bytesToHex(TonWalletV4R2.stateInit(publicKey).refs[0].hash())
        )
    }

    @Test
    fun `state init and address match reference implementation`() {
        val stateInit = TonWalletV4R2.stateInit(publicKey)
        assertEquals(
            "141aeaf912c5274636860031ceb8da6c69382da3cda51a9cdb7f22e6d75ca6c0",
            Hashes.bytesToHex(stateInit.hash())
        )
        val derived = TonWalletV4R2.address(publicKey)
        assertEquals(address, derived.format(bounceable = false))
        assertEquals("0:141aeaf912c5274636860031ceb8da6c69382da3cda51a9cdb7f22e6d75ca6c0", derived.toRaw())
        assertEquals(derived, TonAddress.parse(address))
    }

    @Test
    fun `signed transfer body matches reference implementation`() {
        val result = TonWalletV4R2.signTransfer(
            publicKey,
            seed.copyOf(),
            TonTransfer(
                destination = "UQBVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVR7q",
                amountNano = 100_000_000,
                seqno = 0,
                validUntil = 0xFFFFFFFFL,
                includeStateInit = false
            )
        )
        assertEquals(
            "de90c1496c66bffff04c668788fd7efadfcb5694ae43ae87172b56dec4d5a3ad",
            result.bodyHash
        )
        assertEquals(address, result.address)
    }

    @Test
    fun `boc roundtrip preserves root hash`() {
        val result = TonWalletV4R2.signTransfer(
            publicKey,
            seed.copyOf(),
            TonTransfer(
                destination = "UQBVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVR7q",
                amountNano = 100_000_000,
                seqno = 0,
                validUntil = 0xFFFFFFFFL,
                includeStateInit = true
            )
        )
        val root = TonCell.fromBoc(Base64Codec.decode(result.signedBocBase64))
        assertEquals(2, root.refs.size)
        assertEquals(2, root.refs[0].refs.size)
        val reparsed = TonCell.fromBoc(root.toBoc())
        assertEquals(Hashes.bytesToHex(root.hash()), Hashes.bytesToHex(reparsed.hash()))
    }

    @Test
    fun `reference deployed transfer parses with expected hash`() {
        val root = TonCell.fromBoc(Base64Codec.decode(referenceTransferBoc))
        assertEquals(
            "37bfab0f3ac1e5c6a73cd7d3a60943a991b50c82cf4a9f9c7ce99796634c0285",
            Hashes.bytesToHex(root.hash())
        )
        assertEquals(1, root.refs.size)
        assertEquals(416, root.refs[0].bitLength)
    }

    @Test
    fun `nft transfer external message targets wallet and carries tep62 body`() {
        val nftAddress = "0:" + "ab".repeat(32)
        val signed = TonWalletV4R2.signNftTransfer(
            publicKey,
            seed.copyOf(),
            TonNftTransfer(
                nftAddress = nftAddress,
                destination = "UQBVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVR7q",
                responseDestination = address,
                forwardTonNano = 1,
                amountNano = 50_000_000,
                seqno = 1,
                validUntil = 1_700_000_000
            )
        )

        val root = TonCell.fromBoc(Base64Codec.decode(signed.signedBocBase64))
        val rootBits = root.bits()
        assertEquals(true, rootBits[0])
        assertEquals(false, rootBits[1])
        assertEquals(true, rootBits[4])
        assertEquals(false, rootBits[5])
        val own = TonWalletV4R2.address(publicKey)
        val expectedHash = own.hash.flatMap { byte ->
            (7 downTo 0).map { bit -> (byte.toInt() shr bit) and 1 == 1 }
        }
        assertEquals(expectedHash, rootBits.copyOfRange(15, 15 + 256).toList())

        val body = root.refs.single().refs.single().refs.single()
        val bodyBits = body.bits()
        assertEquals(
            "01011111110011000011110100010100",
            bodyBits.take(32).joinToString("") { if (it) "1" else "0" }
        )
        assertEquals(true, bodyBits[96])
        assertEquals(false, bodyBits[97])
    }

    @Test
    fun `deploy transfer requires all ones timeout`() {
        assertFailsWith<IllegalArgumentException> {
            TonWalletV4R2.signTransfer(
                publicKey,
                seed.copyOf(),
                TonTransfer(
                    destination = "UQBVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVR7q",
                    amountNano = 1,
                    seqno = 0,
                    validUntil = 1_700_000_000,
                    includeStateInit = false
                )
            )
        }
    }

    @Test
    fun `testnet and invalid addresses are rejected`() {
        val testnet = address.replaceRange(0, 1, "k")
        assertFailsWith<IllegalArgumentException> { TonAddress.parse(testnet) }
        assertFailsWith<IllegalArgumentException> { TonAddress.parse("not-an-address") }
        assertTrue(TonAddress.parse(address).hash.size == 32)
    }

    /** 由既有地址哈希派生合法校验和的测试地址。 */
    private fun derivedAddress(xor: Byte): String {
        val base = TonAddress.parse(address)
        val hash = base.hash.copyOf().also { it[0] = (it[0].toInt() xor xor.toInt()).toByte() }
        return TonAddress(0, hash).format(bounceable = false)
    }

    @Test
    fun `jetton transfer signs and body contains op code`() {
        val jetton = TonJettonTransfer(
            jettonWallet = derivedAddress(0x02),
            jettonAmount = java.math.BigInteger("5000000000"),
            destination = derivedAddress(0x01),
            responseDestination = address,
            forwardTonNano = 1L,
            amountNano = 50_000_000L,
            seqno = 3,
            validUntil = 1_700_000_100
        )
        val signed = TonWalletV4R2.signJettonTransfer(publicKey, seed.copyOf(), jetton)
        assertTrue(signed.signedBocBase64.isNotBlank())
        assertTrue(signed.bodyHash.length == 64)
    }

    @Test
    fun `jetton transfer rejects undeployed wallet`() {
        val jetton = TonJettonTransfer(
            jettonWallet = derivedAddress(0x02),
            jettonAmount = java.math.BigInteger("5000000000"),
            destination = derivedAddress(0x01),
            responseDestination = address,
            forwardTonNano = 1L,
            amountNano = 50_000_000L,
            seqno = 0,
            validUntil = 0xFFFFFFFFL
        )
        assertFailsWith<IllegalArgumentException> {
            TonWalletV4R2.signJettonTransfer(publicKey, seed.copyOf(), jetton)
        }
    }

    private companion object {
        const val CODE_BOC =
            "te6ccgECFAEAAtQAART/APSkE/S88sgLAQIBIAIDAgFIBAUE+PKDCNcYINMf0x/THwL4I7vyZO1E0NMf0x/T//QE0VFDuvKhUVG68qIF+QFUEGT5EPKj+AAkpMjLH1JAyx9SMMv/UhD0AMntVPgPAdMHIcAAn2xRkyDXSpbTB9QC+wDoMOAhwAHjACHAAuMAAcADkTDjDQOkyMsfEssfy/8QERITAubQAdDTAyFxsJJfBOAi10nBIJJfBOAC0x8hghBwbHVnvSKCEGRzdHK9sJJfBeAD+kAwIPpEAcjKB8v/ydDtRNCBAUDXIfQEMFyBAQj0Cm+hMbOSXwfgBdM/yCWCEHBsdWe6kjgw4w0DghBkc3RyupJfBuMNBgcCASAICQB4AfoA9AQw+CdvIjBQCqEhvvLgUIIQcGx1Z4MesXCAGFAEywUmzxZY+gIZ9ADLaRfLH1Jgyz8gyYBA+wAGAIpQBIEBCPRZMO1E0IEBQNcgyAHPFvQAye1UAXKwjiOCEGRzdHKDHrFwgBhQBcsFUAPPFiP6AhPLassfyz/JgED7AJJfA+ICASAKCwBZvSQrb2omhAgKBrkPoCGEcNQICEekk30pkQzmkD6f+YN4EoAbeBAUiYcVnzGEAgFYDA0AEbjJftRNDXCx+AA9sp37UTQgQFA1yH0BDACyMoHy//J0AGBAQj0Cm+hMYAIBIA4PABmtznaiaEAga5Drhf/AABmvHfaiaEAQa5DrhY/AAG7SB/oA1NQi+QAFyMoHFcv/ydB3dIAYyMsFywIizxZQBfoCFMtrEszMyXP7AMhAFIEBCPRR8qcCAHCBAQjXGPoA0z/IVCBHgQEI9FHyp4IQbm90ZXB0gBjIywXLAlAGzxZQBPoCFMtqEssfyz/Jc/sAAgBsgQEI1xj6ANM/MFIkgQEI9Fnyp4IQZHN0cnB0gBjIywXLAlAFzxZQA/oCE8tqyx8Syz/Jc/sAAAr0AMntVA=="
    }
}
