package org.gapvault.core.solana

import org.bouncycastle.math.ec.rfc8032.Ed25519
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Hashes

/**
 * Solana 程序派生地址（PDA）计算。
 *
 * 仅用于离线派生关联代币账户（ATA）地址；不涉及私钥。
 * on-curve 判定采用 BouncyCastle 的公钥校验，随机哈希命中小阶点的概率可忽略。
 */
object SolanaPda {

    const val ATA_PROGRAM = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
    const val TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"

    private val PDA_MARKER = "ProgramDerivedAddress".toByteArray(Charsets.US_ASCII)

    /** 派生 owner 与 mint 对应的关联代币账户地址。 */
    fun associatedTokenAddress(
        owner: String,
        mint: String,
        tokenProgram: String = TOKEN_PROGRAM
    ): String {
        val ownerKey = decode32(owner, "持有者地址")
        val mintKey = decode32(mint, "Mint")
        val token = decode32(tokenProgram, "Token Program")
        val program = decode32(ATA_PROGRAM, "ATA Program")
        return findProgramAddress(listOf(ownerKey, token, mintKey), program).first
    }

    /** findProgramAddress：从 255 递减 bump，取第一个不在曲线上的哈希。 */
    fun findProgramAddress(seeds: List<ByteArray>, programId: ByteArray): Pair<String, Int> {
        require(programId.size == 32) { "Solana 程序地址必须为 32 字节" }
        for (bump in 255 downTo 0) {
            val total = seeds.sumOf { it.size } + 1 + programId.size + PDA_MARKER.size
            val data = ByteArray(total)
            var position = 0
            seeds.forEach { seed ->
                seed.copyInto(data, position)
                position += seed.size
            }
            data[position++] = bump.toByte()
            programId.copyInto(data, position)
            position += programId.size
            PDA_MARKER.copyInto(data, position)
            val hash = Hashes.sha256(data)
            if (!isOnCurve(hash)) return Base58.encode(hash) to bump
        }
        throw IllegalStateException("Solana PDA 派生失败")
    }

    /** 判断 32 字节公钥是否落在 ed25519 曲线上。 */
    fun isOnCurve(pubkey: ByteArray): Boolean {
        require(pubkey.size == 32) { "Solana 公钥必须为 32 字节" }
        return try {
            Ed25519.validatePublicKeyFull(pubkey, 0)
        } catch (_: Exception) {
            false
        }
    }

    private fun decode32(text: String, label: String): ByteArray {
        val bytes = runCatching { Base58.decode(text.trim()) }.getOrElse {
            throw IllegalArgumentException("$label 编码非法")
        }
        require(bytes.size == 32) { "$label 必须为 32 字节" }
        return bytes
    }
}
