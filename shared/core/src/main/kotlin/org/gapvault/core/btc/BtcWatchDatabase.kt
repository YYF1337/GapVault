package org.gapvault.core.btc

import org.bitcoindevkit.Persister
import org.bitcoindevkit.Descriptor
import org.bitcoindevkit.KeychainKind
import org.bitcoindevkit.Wallet
import java.io.File

/** BDK 只暂存变更，必须显式写回创建/加载钱包所用的 SQLite 连接。 */
class BtcWatchDatabase private constructor(
    val wallet: Wallet,
    private val connection: Persister
) : AutoCloseable {
    companion object {
        fun open(file: File, receive: String, change: String, network: BtcNetwork): BtcWatchDatabase {
            val existing = file.length() > 0
            val connection = Persister.newSqlite(file.absolutePath)
            try {
                val wallet = Descriptor(receive, network.bdk).use { external ->
                    Descriptor(change, network.bdk).use { internal ->
                        if (existing) Wallet.load(external, internal, connection)
                        else Wallet(external, internal, network.bdk, connection)
                    }
                }
                return BtcWatchDatabase(wallet, connection)
            } catch (failure: Throwable) {
                connection.close()
                throw failure
            }
        }
    }

    fun reveal(keychain: KeychainKind, index: UInt) {
        wallet.revealAddressesTo(keychain, index).forEach { it.destroy() }
        persist()
    }

    fun persist() {
        wallet.persist(connection)
    }

    override fun close() {
        try {
            wallet.close()
        } finally {
            connection.close()
        }
    }
}
