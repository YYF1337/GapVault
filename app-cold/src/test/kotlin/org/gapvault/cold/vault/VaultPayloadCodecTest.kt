package org.gapvault.cold.vault

import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.vault.BtcSingleSigProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VaultPayloadCodecTest {

    @Test
    fun signatureRecordRoundTripKeepsNetworkFields() {
        val record = SignatureRecord(
            id = "record-1",
            chain = "EVM",
            walletLabel = "Main",
            network = "BNB Smart Chain",
            txid = "0xabc",
            timestamp = 1L,
            inputSat = null,
            outputSat = 0,
            feeSat = null,
            warningNames = emptyList(),
            walletId = "wallet-1",
            networkKey = "EVM:56",
            address = "0x1111111111111111111111111111111111111111",
            txType = "eth_sendTransaction",
            targets = listOf("0x2222222222222222222222222222222222222222"),
            counterpartyLabel = "example.test",
            status = "signed"
        )
        val bytes = VaultPayloadCodec.encode(
            seeds = emptyList(),
            wallets = emptyList(),
            records = listOf(record),
            authPolicy = AuthPolicy(),
            addressLabels = emptyMap()
        )
        val payload = VaultPayloadCodec.decode(bytes)
        val decoded = payload.records.single()
        assertEquals("EVM:56", decoded.networkKey)
        assertEquals("wallet-1", decoded.walletId)
        assertEquals(record.address, decoded.address)
        assertEquals("eth_sendTransaction", decoded.txType)
        assertEquals(record.targets, decoded.targets)
        assertEquals("example.test", decoded.counterpartyLabel)
        assertEquals("signed", decoded.status)
    }

    @Test
    fun hiddenNetworksRoundTrip() {
        val bytes = VaultPayloadCodec.encode(
            seeds = emptyList(),
            wallets = emptyList(),
            records = emptyList(),
            authPolicy = AuthPolicy(),
            addressLabels = emptyMap(),
            seedHiddenNetworks = mapOf("seed-1" to setOf("EVM:56", "SOLANA"))
        )
        val payload = VaultPayloadCodec.decode(bytes)
        assertEquals(setOf("EVM:56", "SOLANA"), payload.seedHiddenNetworks["seed-1"])
    }

    @Test
    fun singleSigProfileRoundTrip() {
        val profile = BtcSingleSigProfile(
            id = "single-1",
            label = "Daily",
            network = BtcNetwork.MAINNET,
            addressType = BtcAddressType.NATIVE_SEGWIT,
            account = 0,
            localSeedId = "seed-1",
            fingerprint = "73c5da0a",
            receiveDescriptor = "wpkh(xpub/0/*)#checksum",
            changeDescriptor = "wpkh(xpub/1/*)#checksum",
            note = "note",
            createdAt = 42L
        )
        val bytes = VaultPayloadCodec.encode(
            seeds = emptyList(),
            wallets = emptyList(),
            records = emptyList(),
            authPolicy = AuthPolicy(),
            addressLabels = emptyMap(),
            singleSigProfiles = listOf(profile)
        )
        val payload = VaultPayloadCodec.decode(bytes)
        assertEquals(profile, payload.singleSigProfiles.single())
    }

    @Test
    fun seedPassphraseRoundTrip() {
        val seed = SeedRecord(
            id = "seed-1",
            label = "Main",
            words = "legal winner thank year wave sausage worth useful legal winner thank yellow".toByteArray(),
            note = "n",
            createdAt = 7L,
            passphrase = "TREZOR".toByteArray()
        )
        val bytes = VaultPayloadCodec.encode(
            seeds = listOf(seed),
            wallets = emptyList(),
            records = emptyList(),
            authPolicy = AuthPolicy(),
            addressLabels = emptyMap()
        )
        val decoded = VaultPayloadCodec.decode(bytes).seeds.single()
        assertEquals("TREZOR", decoded.passphraseText())
        assertTrue(decoded.hasPassphrase)
        // 未设置 passphrase 时解码为空
        val plain = VaultPayloadCodec.decode(VaultPayloadCodec.encode(
            seeds = listOf(SeedRecord(
                id = "seed-2",
                label = "Plain",
                words = "legal winner thank year wave sausage worth useful legal winner thank yellow".toByteArray(),
                createdAt = 7L
            )),
            wallets = emptyList(),
            records = emptyList(),
            authPolicy = AuthPolicy(),
            addressLabels = emptyMap()
        )).seeds.single()
        assertEquals("", plain.passphraseText())
        assertFalse(plain.hasPassphrase)
    }
}
