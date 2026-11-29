package org.gapvault.core.utxo

import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.Hashes
import org.gapvault.core.evm.Secp256k1
import java.io.ByteArrayOutputStream

/**
 * Zcash v5 透明交易签名。
 *
 * 采用 ZIP-244 交易标识与签名摘要；Sapling、Orchard 组件为空。
 * 主网分支 ID 为 NU7 的 0x77190AD9，v4 交易已在 NU7 停用。
 */
object ZcashTransaction {

    /** fOverwintered 置位，版本号 5。 */
    private const val VERSION = 0x8000_0005L
    private const val VERSION_GROUP_ID = 0x26A7_270AL
    const val MAINNET_BRANCH_ID = 0x7719_0AD9L

    private const val SIGHASH_ALL = 0x01

    fun sign(
        plan: UtxoPlan,
        privateKey: ByteArray,
        publicKey: ByteArray
    ): SignedUtxo {
        require(plan.chain == Chain.ZEC) { "仅支持 Zcash 交易" }
        require(privateKey.size == 32) { "私钥长度非法" }
        require(publicKey.size == 33) { "公钥必须为压缩格式" }
        val expectedHash = Hashes.hash160(publicKey)
        plan.inputs.forEach { input ->
            require(UtxoAddress.hash160(Chain.ZEC, input.address).contentEquals(expectedHash)) {
                "输入地址与本地私钥不匹配"
            }
        }

        val scriptSigs = plan.inputs.indices.map { index ->
            val digest = signatureHash(plan, index)
            pushData(Secp256k1.signDigest(privateKey, digest, der = true) + SIGHASH_ALL.toByte()) +
                pushData(publicKey)
        }
        val raw = serialize(plan, scriptSigs)
        return SignedUtxo(
            rawTx = Hashes.bytesToHex(raw),
            txid = Hashes.bytesToHex(transactionIdDigest(plan).reversedArray()),
            feeSat = plan.feeSat
        )
    }

    /** 展示用 txid：ZIP-244 摘要反转后与区块浏览器一致。 */
    internal fun transactionId(plan: UtxoPlan): String =
        Hashes.bytesToHex(transactionIdDigest(plan).reversedArray())

    /** 计算指定输入的 ZIP-244 签名摘要。 */
    internal fun signatureHash(plan: UtxoPlan, inputIndex: Int): ByteArray {
        require(inputIndex in plan.inputs.indices) { "输入索引越界" }
        val header = headerDigest(plan)
        val prevouts = prevoutsDigest(plan)
        val sequences = sequenceDigest(plan)
        val outputs = outputsDigest(plan)
        val input = plan.inputs[inputIndex]
        val scriptPubKey = UtxoAddress.scriptPubKey(Chain.ZEC, input.address)
        val txin = blake2b(
            outpoint(input) + u64(input.valueSat) + vector(scriptPubKey) + u32(input.sequence),
            "Zcash___TxInHash"
        )
        val transparentSig = blake2b(
            byteArrayOf(SIGHASH_ALL.toByte()) + prevouts + amountsDigest(plan) + scriptsDigest(plan) +
                sequences + outputs + txin,
            "ZTxIdTranspaHash"
        )
        return blake2b(
            header + transparentSig + saplingDigest() + orchardDigest(),
            txHashPersonalization()
        )
    }

    private fun transactionIdDigest(plan: UtxoPlan): ByteArray {
        val transparent = blake2b(
            prevoutsDigest(plan) + sequenceDigest(plan) + outputsDigest(plan),
            "ZTxIdTranspaHash"
        )
        return blake2b(
            headerDigest(plan) + transparent + saplingDigest() + orchardDigest(),
            txHashPersonalization()
        )
    }

    private fun headerDigest(plan: UtxoPlan): ByteArray = blake2b(
        u32(VERSION) + u32(VERSION_GROUP_ID) + u32(MAINNET_BRANCH_ID) +
            u32(plan.lockTime) + u32(0),
        "ZTxIdHeadersHash"
    )

    private fun prevoutsDigest(plan: UtxoPlan): ByteArray = blake2b(
        plan.inputs.fold(ByteArray(0)) { acc, input -> acc + outpoint(input) },
        "ZTxIdPrevoutHash"
    )

    private fun sequenceDigest(plan: UtxoPlan): ByteArray = blake2b(
        plan.inputs.fold(ByteArray(0)) { acc, input -> acc + u32(input.sequence) },
        "ZTxIdSequencHash"
    )

    private fun outputsDigest(plan: UtxoPlan): ByteArray = blake2b(
        plan.outputs.fold(ByteArray(0)) { acc, output -> acc + serializeOutput(output) },
        "ZTxIdOutputsHash"
    )

    private fun amountsDigest(plan: UtxoPlan): ByteArray = blake2b(
        plan.inputs.fold(ByteArray(0)) { acc, input -> acc + u64(input.valueSat) },
        "ZTxTrAmountsHash"
    )

    private fun scriptsDigest(plan: UtxoPlan): ByteArray = blake2b(
        plan.inputs.fold(ByteArray(0)) { acc, input ->
            acc + vector(UtxoAddress.scriptPubKey(Chain.ZEC, input.address))
        },
        "ZTxTrScriptsHash"
    )

    private fun saplingDigest(): ByteArray = blake2b(ByteArray(0), "ZTxIdSaplingHash")

    private fun orchardDigest(): ByteArray = blake2b(ByteArray(0), "ZTxIdOrchardHash")

    private fun serialize(plan: UtxoPlan, scriptSigs: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u32(VERSION))
        out.write(u32(VERSION_GROUP_ID))
        out.write(u32(MAINNET_BRANCH_ID))
        out.write(u32(plan.lockTime))
        out.write(u32(0))
        out.write(varInt(plan.inputs.size))
        plan.inputs.forEachIndexed { index, input ->
            out.write(outpoint(input))
            out.write(varInt(scriptSigs[index].size))
            out.write(scriptSigs[index])
            out.write(u32(input.sequence))
        }
        out.write(varInt(plan.outputs.size))
        plan.outputs.forEach { out.write(serializeOutput(it)) }
        out.write(0)
        out.write(0)
        out.write(0)
        return out.toByteArray()
    }

    private fun serializeOutput(output: UtxoOutput): ByteArray {
        val script = UtxoAddress.scriptPubKey(Chain.ZEC, output.address)
        return u64(output.valueSat) + vector(script)
    }

    private fun outpoint(input: UtxoInput): ByteArray =
        Hashes.hexToBytes(input.txid).reversedArray() + u32(input.vout.toLong())

    private fun txHashPersonalization(): ByteArray =
        "ZcashTxHash_".toByteArray(Charsets.US_ASCII) + u32(MAINNET_BRANCH_ID)

    private fun blake2b(data: ByteArray, personalization: String): ByteArray =
        blake2b(data, personalization.toByteArray(Charsets.US_ASCII))

    private fun blake2b(data: ByteArray, personalization: ByteArray): ByteArray =
        Hashes.blake2bPersonal(data, 256, personalization)

    private fun vector(data: ByteArray): ByteArray = varInt(data.size) + data

    private fun pushData(data: ByteArray): ByteArray = when {
        data.size < 0x4c -> byteArrayOf(data.size.toByte()) + data
        data.size <= 0xff -> byteArrayOf(0x4c, data.size.toByte()) + data
        else -> byteArrayOf(0x4d, (data.size and 0xff).toByte(), (data.size ushr 8).toByte()) + data
    }

    private fun varInt(value: Int): ByteArray = when {
        value < 0xfd -> byteArrayOf(value.toByte())
        value <= 0xffff -> byteArrayOf(
            0xfd.toByte(),
            (value and 0xff).toByte(),
            ((value ushr 8) and 0xff).toByte()
        )
        else -> byteArrayOf(
            0xfe.toByte(),
            (value and 0xff).toByte(),
            ((value ushr 8) and 0xff).toByte(),
            ((value ushr 16) and 0xff).toByte(),
            ((value ushr 24) and 0xff).toByte()
        )
    }

    private fun u32(value: Long): ByteArray = ByteArray(4) { index ->
        ((value ushr (8 * index)) and 0xff).toByte()
    }

    private fun u64(value: Long): ByteArray = ByteArray(8) { index ->
        ((value ushr (8 * index)) and 0xff).toByte()
    }
}
