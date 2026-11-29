package org.gapvault.view.watch

import android.content.Context
import org.bitcoindevkit.Address
import org.bitcoindevkit.Amount
import org.bitcoindevkit.ChainPosition
import org.bitcoindevkit.Connection
import org.bitcoindevkit.Descriptor
import org.bitcoindevkit.EsploraClient
import org.bitcoindevkit.FeeRate
import org.bitcoindevkit.KeychainKind
import org.bitcoindevkit.Psbt
import org.bitcoindevkit.Transaction
import org.bitcoindevkit.TxBuilder
import org.bitcoindevkit.Wallet
import java.io.File
import kotlin.math.ceil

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
    private val wallet: Wallet,
    val config: WatchWalletConfig
) : AutoCloseable {

    companion object {
        private const val REVEAL_COUNT = 1u

        fun open(context: Context, config: WatchWalletConfig): WatchWallet {
            val receive = Descriptor(config.receiveDescriptor(), config.network.bdk)
            val change = Descriptor(config.changeDescriptor(), config.network.bdk)
            val db = File(context.filesDir, "watch-${config.id}.sqlite")
            val connection = Connection(db.absolutePath)
            // 已有数据库必须 load，否则 BDK 会因钱包记录已存在而报 DataAlreadyExists。
            val wallet = if (db.length() > 0L) {
                Wallet.load(receive, change, connection)
            } else {
                Wallet(receive, change, config.network.bdk, connection)
            }
            runCatching { wallet.revealAddressesTo(KeychainKind.EXTERNAL, REVEAL_COUNT) }
            runCatching { wallet.revealAddressesTo(KeychainKind.INTERNAL, REVEAL_COUNT) }
            return WatchWallet(wallet, config)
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
            } finally {
                update.close()
            }
        } finally {
            request.close()
            client.close()
        }
    }

    /** 读取 Esplora 费率估计；失败时回退到 10 sat/vB。 */
    fun feeRate(esploraUrl: String): Long =
        runCatching {
            val client = EsploraClient(esploraUrl)
            try {
                val estimates: Map<UShort, Double> = client.getFeeEstimates()
                val selected: Double? = listOf(2, 3, 6, 12, 144)
                    .firstNotNullOfOrNull { target -> estimates[target.toUShort()] }
                    ?: estimates.values.minOrNull()
                selected?.let { ceil(it).toLong().coerceIn(1L, 1000L) } ?: 10L
            } finally {
                client.close()
            }
        }.getOrDefault(10L)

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
        runCatching { wallet.revealAddressesTo(KeychainKind.EXTERNAL, (index + 1).toUInt()) }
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
            return psbt.serialize()
        } finally {
            psbt.close()
        }
    }

    @Synchronized
    fun combine(vararg psbtBase64: String): String {
        require(psbtBase64.size >= 2) { "至少需要两个 PSBT" }
        var merged = Psbt(psbtBase64.first())
        try {
            for (index in 1 until psbtBase64.size) {
                val next = Psbt(psbtBase64[index])
                val combined = merged.combine(next)
                next.close()
                merged.close()
                merged = combined
            }
            return merged.serialize()
        } finally {
            merged.close()
        }
    }

    @Synchronized
    fun finalize(psbtBase64: String): String {
        val psbt = Psbt(psbtBase64)
        try {
            val result = psbt.finalize()
            require(result.couldFinalize) { "PSBT 签名不足，无法完成" }
            return result.psbt.serialize()
        } finally {
            psbt.close()
        }
    }

    @Synchronized
    fun extractTransaction(psbtBase64: String): String {
        val psbt = Psbt(psbtBase64)
        try {
            return psbt.extractTx().serialize().joinToString("") {
                it.toString(16).padStart(2, '0')
            }
        } finally {
            psbt.close()
        }
    }

    fun broadcast(esploraUrl: String, txHex: String) {
        val tx = Transaction(
            txHex.chunked(2).map { it.toInt(16).toUByte() }
        )
        try {
            EsploraClient(esploraUrl).use { client -> client.broadcast(tx) }
        } finally {
            tx.close()
        }
    }

    fun txidOf(txHex: String): String {
        val tx = Transaction(
            txHex.chunked(2).map { it.toInt(16).toUByte() }
        )
        return try {
            tx.computeTxid()
        } finally {
            tx.close()
        }
    }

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
                        position.confirmationBlockTime.confirmationTime?.toLong()?.times(1000L)
                    is ChainPosition.Unconfirmed ->
                        position.timestamp?.toLong()?.times(1000L)
                    else -> null
                }
                WatchTx(tx.computeTxid(), sent, received, height, timestamp)
            } finally {
                canonical.destroy()
            }
        }

    override fun close() {
        wallet.close()
    }
}
