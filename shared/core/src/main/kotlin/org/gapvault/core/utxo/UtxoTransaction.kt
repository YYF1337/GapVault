package org.gapvault.core.utxo

import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Bech32
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.chain.Hashes
import org.gapvault.core.evm.Secp256k1
import java.io.ByteArrayOutputStream
import java.math.BigInteger

/** UTXO 链的输入脚本类型。 */
enum class UtxoScriptType { P2PKH, P2WPKH }

/** UTXO 链参数；覆盖冷端已支持原生转账的链。 */
data class UtxoChainParams(
    val chain: Chain,
    val p2pkhVersion: ByteArray?,
    val bech32Hrp: String?,
    val forkId: Int? = null
) {
    val supportsSegwit: Boolean
        get() = bech32Hrp != null
}

object UtxoChains {

    val LITECOIN = UtxoChainParams(
        chain = Chain.LTC,
        p2pkhVersion = byteArrayOf(0x30),
        bech32Hrp = "ltc"
    )
    val DOGECOIN = UtxoChainParams(
        chain = Chain.DOGE,
        p2pkhVersion = byteArrayOf(0x1e),
        bech32Hrp = null
    )
    val BITCOIN_CASH = UtxoChainParams(
        chain = Chain.BCH,
        p2pkhVersion = null,
        bech32Hrp = null,
        forkId = 0
    )
    val ZCASH = UtxoChainParams(
        chain = Chain.ZEC,
        p2pkhVersion = byteArrayOf(0x1c, 0xb8.toByte()),
        bech32Hrp = null
    )

    fun forChain(chain: Chain): UtxoChainParams = when (chain) {
        Chain.LTC -> LITECOIN
        Chain.DOGE -> DOGECOIN
        Chain.BCH -> BITCOIN_CASH
        Chain.ZEC -> ZCASH
        else -> throw IllegalArgumentException("${chain.displayName} 不是已支持的 UTXO 转账链")
    }
}

/** 一笔待花费的 UTXO；地址必须属于本机钱包。 */
data class UtxoInput(
    val txid: String,
    val vout: Int,
    val valueSat: Long,
    val address: String,
    val sequence: Long = 0xffff_ffffL
) {
    init {
        require(txid.matches(Regex("[0-9a-fA-F]{64}"))) { "UTXO txid 格式非法" }
        require(vout >= 0) { "UTXO vout 非法" }
        require(valueSat > 0) { "UTXO 金额必须大于 0" }
        require(sequence in 0..0xffff_ffffL) { "UTXO sequence 非法" }
    }
}

data class UtxoOutput(
    val address: String,
    val valueSat: Long
) {
    init {
        require(valueSat > 0) { "输出金额必须大于 0" }
    }
}

/** 冷端核对后的 UTXO 转账计划。 */
data class UtxoPlan(
    val chain: Chain,
    val inputs: List<UtxoInput>,
    val outputs: List<UtxoOutput>,
    val lockTime: Long = 0
) {
    init {
        require(inputs.isNotEmpty()) { "缺少 UTXO 输入" }
        require(outputs.isNotEmpty()) { "缺少输出" }
        require(lockTime in 0..0xffff_ffffL) { "lockTime 非法" }
        require(inputs.map { it.txid.lowercase() to it.vout }.distinct().size == inputs.size) {
            "存在重复 UTXO 输入"
        }
        UtxoChains.forChain(chain)
        inputs.forEach { UtxoAddress.scriptPubKey(chain, it.address) }
        outputs.forEach { UtxoAddress.scriptPubKey(chain, it.address) }
    }

    val totalInputSat: Long = inputs.sumOf { it.valueSat }
    val totalOutputSat: Long = outputs.sumOf { it.valueSat }
    val feeSat: Long = totalInputSat - totalOutputSat

    init {
        require(feeSat >= 0) { "手续费不能为负" }
    }
}

data class SignedUtxo(
    val rawTx: String,
    val txid: String,
    val feeSat: Long
)

/** UTXO 地址解析与脚本构造。 */
object UtxoAddress {

    fun scriptType(chain: Chain, address: String): UtxoScriptType = when (chain) {
        Chain.LTC -> if (address.lowercase().startsWith("ltc1")) {
            UtxoScriptType.P2WPKH
        } else {
            UtxoScriptType.P2PKH
        }
        Chain.DOGE, Chain.BCH -> UtxoScriptType.P2PKH
        Chain.ZEC -> {
            require(address.startsWith("t1")) { "仅支持 Zcash 透明 t1 地址" }
            UtxoScriptType.P2PKH
        }
        else -> throw IllegalArgumentException("${chain.displayName} 不是已支持的 UTXO 转账链")
    }

    fun scriptPubKey(chain: Chain, address: String): ByteArray {
        val hash = hash160(chain, address)
        return when (scriptType(chain, address)) {
            UtxoScriptType.P2PKH -> p2pkhScript(hash)
            UtxoScriptType.P2WPKH -> byteArrayOf(0x00, 0x14) + hash
        }
    }

    fun hash160(chain: Chain, address: String): ByteArray = when (chain) {
        Chain.LTC -> {
            if (scriptType(chain, address) == UtxoScriptType.P2WPKH) {
                val (hrp, words) = Bech32.decodeWords(address)
                require(hrp == "ltc") { "Litecoin 地址前缀非法" }
                require(words.isNotEmpty() && words.first() == 0) { "仅支持 P2WPKH" }
                val program = Bech32.wordsToBytes(words.drop(1))
                require(program.size == 20) { "Litecoin 地址长度非法" }
                program
            } else {
                base58Hash(address, byteArrayOf(0x30))
            }
        }
        Chain.DOGE -> base58Hash(address, byteArrayOf(0x1e))
        Chain.BCH -> {
            val payload = ChainAddresses.cashaddrDecode(address)
            require(payload.size == 21 && payload[0] == 0.toByte()) {
                "仅支持 Bitcoin Cash P2PKH"
            }
            payload.copyOfRange(1, 21)
        }
        Chain.ZEC -> base58Hash(address, byteArrayOf(0x1c, 0xb8.toByte()))
        else -> throw IllegalArgumentException("${chain.displayName} 不是已支持的 UTXO 转账链")
    }

    private fun base58Hash(address: String, expectedVersion: ByteArray): ByteArray {
        val payload = Base58.decodeCheck(address)
        require(payload.size == expectedVersion.size + 20) { "地址长度非法" }
        require(payload.copyOfRange(0, expectedVersion.size).contentEquals(expectedVersion)) {
            "地址版本不匹配"
        }
        return payload.copyOfRange(expectedVersion.size, payload.size)
    }

    private fun p2pkhScript(hash: ByteArray): ByteArray =
        byteArrayOf(0x76, 0xa9.toByte(), 0x14) + hash + byteArrayOf(0x88.toByte(), 0xac.toByte())
}

/** UTXO 交易签名；支持 LTC P2PKH/P2WPKH、DOGE P2PKH、BCH P2PKH、ZEC 透明 P2PKH。 */
object UtxoTransaction {

    private const val SIGHASH_ALL = 0x01
    private const val SIGHASH_FORKID = 0x40

    fun sign(
        plan: UtxoPlan,
        privateKey: ByteArray,
        publicKey: ByteArray
    ): SignedUtxo {
        if (plan.chain == Chain.ZEC) {
            return ZcashTransaction.sign(plan, privateKey, publicKey)
        }
        val params = UtxoChains.forChain(plan.chain)
        require(privateKey.size == 32) { "私钥长度非法" }
        require(publicKey.size == 33) { "公钥必须为压缩格式" }
        val expectedHash = Hashes.hash160(publicKey)
        plan.inputs.forEach { input ->
            require(UtxoAddress.hash160(plan.chain, input.address).contentEquals(expectedHash)) {
                "输入地址与本地私钥不匹配"
            }
        }

        val scriptSigs = arrayOfNulls<ByteArray>(plan.inputs.size)
        val witnesses = arrayOfNulls<List<ByteArray>>(plan.inputs.size)
        val hasSegwit = plan.inputs.any {
            UtxoAddress.scriptType(plan.chain, it.address) == UtxoScriptType.P2WPKH
        }

        plan.inputs.forEachIndexed { index, input ->
            val type = UtxoAddress.scriptType(plan.chain, input.address)
            val scriptPubKey = UtxoAddress.scriptPubKey(plan.chain, input.address)
            when {
                type == UtxoScriptType.P2WPKH -> {
                    val scriptCode = UtxoAddress.scriptPubKey(plan.chain, input.address)
                        .let { p2pkhFromWitness(it) }
                    val digest = bip143Digest(
                        plan = plan,
                        index = index,
                        scriptCode = scriptCode,
                        valueSat = input.valueSat,
                        hashType = SIGHASH_ALL,
                        forkId = null
                    )
                    val signature = derSignature(privateKey, digest) + byteArrayOf(SIGHASH_ALL.toByte())
                    scriptSigs[index] = ByteArray(0)
                    witnesses[index] = listOf(signature, publicKey)
                }
                plan.chain == Chain.BCH -> {
                    val digest = bip143Digest(
                        plan = plan,
                        index = index,
                        scriptCode = scriptPubKey,
                        valueSat = input.valueSat,
                        hashType = SIGHASH_ALL or SIGHASH_FORKID,
                        forkId = params.forkId ?: 0
                    )
                    val signature = derSignature(
                        privateKey,
                        digest
                    ) + byteArrayOf((SIGHASH_ALL or SIGHASH_FORKID).toByte())
                    scriptSigs[index] = pushData(signature) + pushData(publicKey)
                }
                else -> {
                    val digest = legacyDigest(
                        plan = plan,
                        index = index,
                        scriptCode = scriptPubKey,
                        hashType = SIGHASH_ALL
                    )
                    val signature = derSignature(privateKey, digest) + byteArrayOf(SIGHASH_ALL.toByte())
                    scriptSigs[index] = pushData(signature) + pushData(publicKey)
                }
            }
        }

        val witnessList = if (hasSegwit || witnesses.any { it != null }) {
            witnesses.map { it ?: emptyList<ByteArray>() }
        } else {
            null
        }
        val raw = serialize(
            plan = plan,
            scriptSigs = scriptSigs.map { it ?: ByteArray(0) },
            witnesses = witnessList
        )
        val txid = if (witnessList == null) {
            Hashes.bytesToHex(Hashes.doubleSha256(raw).reversedArray())
        } else {
            Hashes.bytesToHex(
                Hashes.doubleSha256(serialize(plan, scriptSigs.map { it ?: ByteArray(0) }, null))
                    .reversedArray()
            )
        }
        return SignedUtxo(rawTx = Hashes.bytesToHex(raw), txid = txid, feeSat = plan.feeSat)
    }

    /** 计算转账手续费；只用于展示与上限校验。 */
    fun feeSat(inputs: List<UtxoInput>, outputs: List<UtxoOutput>): Long =
        inputs.sumOf { it.valueSat } - outputs.sumOf { it.valueSat }

    private fun p2pkhFromWitness(scriptPubKey: ByteArray): ByteArray {
        require(scriptPubKey.size == 22 && scriptPubKey[0] == 0.toByte() && scriptPubKey[1] == 0x14.toByte()) {
            "P2WPKH 脚本非法"
        }
        val hash = scriptPubKey.copyOfRange(2, 22)
        return byteArrayOf(0x76, 0xa9.toByte(), 0x14) + hash + byteArrayOf(0x88.toByte(), 0xac.toByte())
    }

    private fun legacyDigest(
        plan: UtxoPlan,
        index: Int,
        scriptCode: ByteArray,
        hashType: Int
    ): ByteArray {
        val scripts = MutableList(plan.inputs.size) { ByteArray(0) }
        scripts[index] = scriptCode
        val body = serialize(plan, scripts, null)
        return Hashes.doubleSha256(body + u32(hashType.toLong()))
    }

    private fun bip143Digest(
        plan: UtxoPlan,
        index: Int,
        scriptCode: ByteArray,
        valueSat: Long,
        hashType: Int,
        forkId: Int?
    ): ByteArray {
        val outpoints = ByteArrayOutputStream()
        plan.inputs.forEach { outpoints.write(leTxid(it.txid)); outpoints.write(u32(it.vout.toLong())) }
        val sequences = ByteArrayOutputStream()
        plan.inputs.forEach { sequences.write(u32(it.sequence)) }
        val outputs = ByteArrayOutputStream()
        plan.outputs.forEach { outputs.write(serializeOutput(plan.chain, it)) }

        val preimage = ByteArrayOutputStream()
        preimage.write(u32(2))
        preimage.write(Hashes.doubleSha256(outpoints.toByteArray()))
        preimage.write(Hashes.doubleSha256(sequences.toByteArray()))
        preimage.write(leTxid(plan.inputs[index].txid))
        preimage.write(u32(plan.inputs[index].vout.toLong()))
        preimage.write(varInt(scriptCode.size))
        preimage.write(scriptCode)
        preimage.write(u64(valueSat))
        preimage.write(u32(plan.inputs[index].sequence))
        preimage.write(Hashes.doubleSha256(outputs.toByteArray()))
        preimage.write(u32(plan.lockTime))
        val type = if (forkId != null) hashType or (forkId shl 8) else hashType
        preimage.write(u32(type.toLong()))
        return Hashes.doubleSha256(preimage.toByteArray())
    }

    private fun serialize(
        plan: UtxoPlan,
        scriptSigs: List<ByteArray>,
        witnesses: List<List<ByteArray>>?
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u32(2))
        if (witnesses != null) {
            out.write(0x00)
            out.write(0x01)
        }
        out.write(varInt(plan.inputs.size))
        plan.inputs.forEachIndexed { index, input ->
            out.write(leTxid(input.txid))
            out.write(u32(input.vout.toLong()))
            out.write(varInt(scriptSigs[index].size))
            out.write(scriptSigs[index])
            out.write(u32(input.sequence))
        }
        out.write(varInt(plan.outputs.size))
        plan.outputs.forEach { out.write(serializeOutput(plan.chain, it)) }
        if (witnesses != null) {
            witnesses.forEach { stack ->
                out.write(varInt(stack.size))
                stack.forEach { item ->
                    out.write(varInt(item.size))
                    out.write(item)
                }
            }
        }
        out.write(u32(plan.lockTime))
        return out.toByteArray()
    }

    private fun serializeOutput(chain: Chain, output: UtxoOutput): ByteArray {
        val script = UtxoAddress.scriptPubKey(chain, output.address)
        val out = ByteArrayOutputStream()
        out.write(u64(output.valueSat))
        out.write(varInt(script.size))
        out.write(script)
        return out.toByteArray()
    }

    private fun derSignature(privateKey: ByteArray, digest: ByteArray): ByteArray =
        Secp256k1.signDigest(privateKey, digest, der = true)

    private fun leTxid(txid: String): ByteArray =
        Hashes.hexToBytes(txid).reversedArray()

    private fun pushData(data: ByteArray): ByteArray = when {
        data.size < 0x4c -> byteArrayOf(data.size.toByte()) + data
        data.size <= 0xff -> byteArrayOf(0x4c, data.size.toByte()) + data
        else -> byteArrayOf(0x4d, (data.size and 0xff).toByte(), (data.size ushr 8).toByte()) + data
    }

    private fun varInt(value: Int): ByteArray = when {
        value < 0xfd -> byteArrayOf(value.toByte())
        value <= 0xffff -> byteArrayOf(0xfd.toByte(), (value and 0xff).toByte(), ((value ushr 8) and 0xff).toByte())
        else -> byteArrayOf(
            0xfe.toByte(),
            (value and 0xff).toByte(),
            ((value ushr 8) and 0xff).toByte(),
            ((value ushr 16) and 0xff).toByte(),
            ((value ushr 24) and 0xff).toByte()
        )
    }

    private fun u32(value: Long): ByteArray = ByteArray(4) { i ->
        ((value ushr (8 * i)) and 0xff).toByte()
    }

    private fun u64(value: Long): ByteArray = ByteArray(8) { i ->
        ((value ushr (8 * i)) and 0xff).toByte()
    }
}
