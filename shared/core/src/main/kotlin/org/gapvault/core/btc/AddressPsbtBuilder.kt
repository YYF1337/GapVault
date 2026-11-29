package org.gapvault.core.btc

import org.bitcoindevkit.Address
import org.gapvault.core.util.Base64Codec

/**
 * 仅持有地址的观察钱包构造未签名 PSBT v0。
 *
 * 输入携带 `non_witness_utxo`，兼容 P2PKH、P2SH、P2WPKH 与 P2TR；
 * 不包含 BIP32 派生信息，由冷端按输入脚本匹配钱包后签名。
 */
object AddressPsbtBuilder {

    data class Utxo(val txid: String, val vout: Int, val valueSat: Long)

    private const val DUST = 546L

    fun build(
        watchedAddress: String,
        utxos: List<Utxo>,
        previousTransactions: Map<String, ByteArray>,
        recipient: String,
        amountSat: Long,
        feeRateSatPerVb: Long
    ): String {
        require(amountSat > 0) { "金额必须大于零" }
        require(utxos.isNotEmpty()) { "地址没有可用 UTXO" }
        require(feeRateSatPerVb in 1..1000) { "费率超出范围" }
        val ourScript = scriptOf(watchedAddress)
        val recipientScript = scriptOf(recipient)
        val inputVb = inputVsize(ourScript)
        val changeVb = 9 + ourScript.size
        val recipientVb = 9 + recipientScript.size
        val chosen = select(utxos, amountSat, feeRateSatPerVb, inputVb, recipientVb, changeVb)
        val selected = chosen.map { utxo ->
            val prev = previousTransactions[utxo.txid]
                ?: throw IllegalArgumentException("缺少前序交易 ${utxo.txid}")
            utxo to prev
        }
        val totalIn = chosen.sumOf { it.valueSat }
        val baseVb = 10 + chosen.size * inputVb + recipientVb

        var change = totalIn - amountSat - baseVb * feeRateSatPerVb
        if (change >= DUST) {
            change -= changeVb * feeRateSatPerVb
        }
        validAmounts(amountSat, totalIn, baseVb, changeVb, feeRateSatPerVb, change)
        val includeChange = change >= DUST

        val tx = unsignedTx(chosen, recipientScript, amountSat, ourScript, includeChange, change)
        return Base64Codec.encode(psbt(tx, selected.map { it.second }, if (includeChange) 2 else 1))
    }

    /** 由大到小挑选最少输入，避免为小额支付动用全部 UTXO。 */
    private fun select(
        utxos: List<Utxo>,
        amountSat: Long,
        feeRate: Long,
        inputVb: Int,
        recipientVb: Int,
        changeVb: Int
    ): List<Utxo> {
        val chosen = mutableListOf<Utxo>()
        var total = 0L
        for (utxo in utxos.sortedWith(compareByDescending<Utxo> { it.valueSat }.thenBy { it.txid })) {
            chosen += utxo
            total += utxo.valueSat
            val need = amountSat +
                (10 + chosen.size * inputVb + recipientVb + changeVb) * feeRate
            if (total >= need) break
        }
        val minimum = amountSat + (10 + chosen.size * inputVb + recipientVb) * feeRate
        require(total >= minimum) {
            "余额不足：需要 $minimum sat，可用 $total sat"
        }
        return chosen
    }

    private fun validAmounts(
        amountSat: Long,
        totalIn: Long,
        baseVb: Int,
        changeVb: Int,
        feeRate: Long,
        change: Long
    ) {
        val minimumFee = (baseVb + if (change >= DUST) changeVb else 0) * feeRate
        require(totalIn >= amountSat + minimumFee) {
            "余额不足：需要 ${amountSat + minimumFee} sat，可用 $totalIn sat"
        }
    }

    private fun inputVsize(script: ByteArray): Int = when {
        script.size == 22 && script[0] == 0x00.toByte() -> 68
        script.size == 34 && script[0] == 0x51.toByte() -> 58
        script.size == 23 && script[0] == 0xa9.toByte() -> 91
        else -> 148
    }

    private fun scriptOf(address: String): ByteArray =
        Address(address, BtcNetwork.MAINNET.bdk).scriptPubkey()
            .toBytes()
            .map { it.toByte() }
            .toByteArray()

    private fun unsignedTx(
        utxos: List<Utxo>,
        recipientScript: ByteArray,
        amountSat: Long,
        changeScript: ByteArray,
        includeChange: Boolean,
        change: Long
    ): ByteArray {
        val out = ArrayList<ByteArray>()
        out += byteArrayOf(0x02, 0x00, 0x00, 0x00)
        out += varInt(utxos.size.toLong())
        for (utxo in utxos) {
            out += hexToBytes(utxo.txid).reversedArray()
            out += le32(utxo.vout.toLong())
            out += varInt(0)
            out += byteArrayOf(0xfd.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte())
        }
        out += varInt((if (includeChange) 2 else 1).toLong())
        out += output(recipientScript, amountSat)
        if (includeChange) out += output(changeScript, change)
        out += byteArrayOf(0x00, 0x00, 0x00, 0x00)
        return out.reduce { acc, bytes -> acc + bytes }
    }

    private fun output(script: ByteArray, value: Long): ByteArray =
        le64(value) + varInt(script.size.toLong()) + script

    private fun psbt(tx: ByteArray, previousTransactions: List<ByteArray>, outputCount: Int): ByteArray {
        val out = ArrayList<ByteArray>()
        out += byteArrayOf(0x70, 0x73, 0x62, 0x74, 0xff.toByte())
        out += byteArrayOf(0x01, 0x00) + varInt(tx.size.toLong()) + tx
        out += byteArrayOf(0x00)
        for (prev in previousTransactions) {
            out += byteArrayOf(0x01, 0x00) + varInt(prev.size.toLong()) + prev
            out += byteArrayOf(0x00)
        }
        repeat(outputCount) { out += byteArrayOf(0x00) }
        return out.reduce { acc, bytes -> acc + bytes }
    }

    private fun varInt(value: Long): ByteArray = when {
        value < 0xfd -> byteArrayOf(value.toByte())
        value <= 0xffff -> byteArrayOf(0xfd.toByte(), (value and 0xff).toByte(), ((value shr 8) and 0xff).toByte())
        else -> byteArrayOf(
            0xfe.toByte(),
            (value and 0xff).toByte(),
            ((value shr 8) and 0xff).toByte(),
            ((value shr 16) and 0xff).toByte(),
            ((value shr 24) and 0xff).toByte()
        )
    }

    private fun le32(value: Long): ByteArray = ByteArray(4) { i -> ((value shr (8 * i)) and 0xff).toByte() }

    private fun le64(value: Long): ByteArray = ByteArray(8) { i -> ((value shr (8 * i)) and 0xff).toByte() }

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "交易 ID 非法" }
        return ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
