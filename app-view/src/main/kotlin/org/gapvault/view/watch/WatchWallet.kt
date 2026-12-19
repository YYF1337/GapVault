package org.gapvault.view.watch

import android.content.Context
import org.bitcoindevkit.Address
import org.bitcoindevkit.Amount
import org.bitcoindevkit.ChainPosition
import org.bitcoindevkit.EsploraClient
import org.bitcoindevkit.FeeRate
import org.bitcoindevkit.KeychainKind
import org.bitcoindevkit.Transaction
import org.bitcoindevkit.TxBuilder
import org.gapvault.core.btc.BtcWatchDatabase
import org.gapvault.core.btc.PsbtOps
import org.gapvault.core.chain.Hashes
import java.io.File

data class WatchTx(
    val txid: String,
    val sentSat: Long,
    val receivedSat: Long,
    val height: Int?,
    val timestamp: Long?
)

/**
 * 观察端只读钱包。
 *
 * 使用 BDK 与持久化 SQLite 文件保存链上扫描结果，只持有公钥描述符。
 */
class WatchWallet private constructor(
    private val database: BtcWatchDatabase,
    val config: WatchWalletConfig
) : AutoCloseable {

    private val wallet get() = database.wallet

    companion object {
        private const val REVEAL_COUNT = 1u

        fun open(context: Context, config: WatchWalletConfig): WatchWallet {
            val database = BtcWatchDatabase.open(
                File(context.filesDir, "watch-${config.id}.sqlite"),
                config.receiveDescriptor(), config.changeDescriptor(), config.network
            )
            try {
                database.reveal(KeychainKind.EXTERNAL, REVEAL_COUNT)
                database.reveal(KeychainKind.INTERNAL, REVEAL_COUNT)
                return WatchWallet(database, config)
            } catch (failure: Throwable) {
                database.close()
                throw failure
            }
        }
    }

    @Synchronized
    fun sync(esploraUrl: String) {
        val client = EsploraClient(esploraUrl)
        val request = wallet.startSyncWithRevealedSpks().build()
        try {
            val update = client.sync(request, 25uL)
            try {
                wallet.applyUpdate(update)
                database.persist()
            } finally {
                update.close()
            }
        } finally {
            request.close()
            client.close()
        }
    }

    @Synchronized
    fun balanceSat(): Long {
        val balance = wallet.balance()
        return try {
            balance.trustedSpendable.toSat().toLong()
        } finally {
            balance.destroy()
        }
    }

    @Synchronized
    fun receiveAddress(index: Int): String =
        wallet.peekAddress(KeychainKind.EXTERNAL, index.toUInt()).address.toString()

    /** 派生到指定收款索引，供同步时跟踪已展示过的地址。 */
    @Synchronized
    fun revealReceive(index: Int) {
        require(index in 0 until Int.MAX_VALUE)
        database.reveal(KeychainKind.EXTERNAL, index.toUInt() + 1u)
    }

    @Synchronized
    fun changeAddress(index: Int): String =
        wallet.peekAddress(KeychainKind.INTERNAL, index.toUInt()).address.toString()

    @Synchronized
    fun buildPsbt(recipient: String, amountSat: Long, feeRateSatPerVb: Long): String {
        val address = Address(recipient, config.network.bdk)
        val psbt = TxBuilder()
            .addRecipient(address.scriptPubkey(), Amount.fromSat(amountSat.toULong()))
            .feeRate(FeeRate.fromSatPerVb(feeRateSatPerVb.toULong()))
            .finish(wallet)
        try {
            database.persist()
            return psbt.serialize()
        } finally {
            psbt.close()
        }
    }

    @Synchronized
    fun combine(vararg psbtBase64: String): String = PsbtOps.combine(*psbtBase64)

    @Synchronized
    fun finalize(psbtBase64: String): String = PsbtOps.finalize(psbtBase64)

    @Synchronized
    fun extractTransaction(psbtBase64: String): String =
        PsbtOps.extractTransaction(psbtBase64)

    fun broadcast(esploraUrl: String, txHex: String) {
        val tx = Transaction(
            Hashes.hexToBytes(txHex)
        )
        try {
            EsploraClient(esploraUrl).use { client -> client.broadcast(tx) }
        } finally {
            tx.close()
        }
    }

    fun txidOf(txHex: String): String = PsbtOps.txidOfTransactionHex(txHex)

    @Synchronized
    fun transactions(): List<WatchTx> =
        wallet.transactions().mapNotNull { canonical ->
            try {
                val tx = canonical.transaction
                val values = wallet.sentAndReceived(tx)
                val sent = values.sent.toSat().toLong()
                val received = values.received.toSat().toLong()
                values.destroy()
                val position = canonical.chainPosition
                val height = (position as? ChainPosition.Confirmed)
                    ?.confirmationBlockTime?.blockId?.height?.toInt()
                val timestamp = when (position) {
                    is ChainPosition.Confirmed ->
                        position.confirmationBlockTime.confirmationTime.toLong() * 1000L
                    is ChainPosition.Unconfirmed ->
                        position.timestamp?.toLong()?.times(1000L)
                }
                WatchTx(tx.computeTxid().use { it.toString() }, sent, received, height, timestamp)
            } finally {
                canonical.destroy()
            }
        }

    override fun close() {
        database.close()
    }
}
