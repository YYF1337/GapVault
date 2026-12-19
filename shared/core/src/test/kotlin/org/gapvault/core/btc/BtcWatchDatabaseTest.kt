package org.gapvault.core.btc

import org.bitcoindevkit.KeychainKind
import org.gapvault.core.vault.SeedMaterial
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class BtcWatchDatabaseTest {
    @Test
    fun reopensWithPersistedAddressIndexes(@TempDir directory: File) {
        val file = File(directory, "watch.sqlite")
        val network = BtcNetwork.MAINNET
        val type = BtcAddressType.NATIVE_SEGWIT
        val words = List(11) { "abandon" } + "about"
        SeedMaterial.fromWords(words).use { seed ->
            val external = BtcSingleSigWallet.descriptor(seed, network, type)
            val internal = BtcSingleSigWallet.descriptor(seed, network, type, change = true)
            BtcWatchDatabase.open(file, external, internal, network).use {
                it.reveal(KeychainKind.EXTERNAL, 9u)
                it.reveal(KeychainKind.INTERNAL, 2u)
            }
            // 描述符不匹配时不可静默重建或覆盖已有数据库。
            assertFails { BtcWatchDatabase.open(file, internal, external, network).close() }
            BtcWatchDatabase.open(file, external, internal, network).use {
                assertEquals(9u, it.wallet.derivationIndex(KeychainKind.EXTERNAL))
                assertEquals(2u, it.wallet.derivationIndex(KeychainKind.INTERNAL))
            }
        }
    }
}
