/*
 * SLIP-0039: Shamir's Secret-Sharing for Mnemonic Codes.
 *
 * 算法移植自 trezor/python-shamir-mnemonic（MIT 许可）。
 * Copyright (c) 2018 Andrew R. Kozlik
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package org.gapvault.core.backup.slip39

import java.security.SecureRandom

/** 单个成员组的阈值与成员数。 */
data class GroupSpec(val memberThreshold: Int, val memberCount: Int)

/** 一组已提供分片的元数据；[provided] 为本次提供的份数，[maxMemberIndex] 为最大成员索引。 */
data class Slip39GroupInfo(
    val groupIndex: Int,
    val memberThreshold: Int,
    val provided: Int,
    val maxMemberIndex: Int
)

/**
 * 分片集合的元数据。
 *
 * SLIP-39 分片不编码成员总数，[groups] 只反映本次提供的分片；
 * 原始总份数无法从分片内容恢复。
 */
data class Slip39ShareInfo(
    val groupThreshold: Int,
    val groupCount: Int,
    val groups: List<Slip39GroupInfo>
) {
    /** 单组备份；应用生成的备份均属此类。 */
    val isSingleGroup: Boolean
        get() = groupCount == 1 && groups.size == 1

    /** 单组备份的成员阈值。 */
    val memberThreshold: Int
        get() = groups.first().memberThreshold

    /** 本次提供的分片总数。 */
    val providedShares: Int
        get() = groups.sumOf { it.provided }
}

/** SLIP-39 输入或恢复失败。 */
class Slip39Exception(message: String) : IllegalArgumentException(message)

/**
 * SLIP-39 助记词分片与恢复。
 *
 * 生成返回完整的 SLIP-39 助记词字符串；主秘密仅以字节数组流转，
 * 中间密钥与秘密缓冲区用后清零。
 */
object Slip39 {

    private val random = SecureRandom()

    /**
     * 将主秘密拆分为 SLIP-39 助记词。
     *
     * [masterSecret] 为 null 时按 [masterSecretLengthBytes]（16 或 32 字节）随机生成。
     * [iterationExponent] 取值为 0..15；[extendable] 对应可扩展备份标志。
     * 返回值为扁平化的完整助记词列表，按组顺序排列。
     */
    fun generate(
        groupThreshold: Int,
        groups: List<GroupSpec>,
        masterSecret: ByteArray? = null,
        passphrase: ByteArray = ByteArray(0),
        iterationExponent: Int = 0,
        extendable: Boolean = false,
        masterSecretLengthBytes: Int = 32,
    ): List<String> {
        if (groups.isEmpty()) {
            throw Slip39Exception("组列表不能为空")
        }
        if (groupThreshold < 1 || groupThreshold > groups.size) {
            throw Slip39Exception("组阈值必须在 1 到 ${groups.size} 之间")
        }
        groups.forEachIndexed { index, group ->
            if (group.memberThreshold < 1) {
                throw Slip39Exception("第 ${index + 1} 组成员阈值必须为正数")
            }
            if (group.memberCount < group.memberThreshold) {
                throw Slip39Exception("第 ${index + 1} 组成员阈值不能大于成员数")
            }
            if (group.memberCount > Slip39Constants.MAX_SHARE_COUNT) {
                throw Slip39Exception("第 ${index + 1} 组成员数不能超过 ${Slip39Constants.MAX_SHARE_COUNT}")
            }
            if (group.memberThreshold == 1 && group.memberCount > 1) {
                throw Slip39Exception("第 ${index + 1} 组成员阈值为 1 时只能生成 1 份共享")
            }
        }
        if (iterationExponent < 0 || iterationExponent >= (1 shl Slip39Constants.ITERATION_EXP_LENGTH_BITS)) {
            throw Slip39Exception("迭代指数必须在 0 到 15 之间")
        }
        if (passphrase.any { it.toInt() !in 32..126 }) {
            throw Slip39Exception("口令只能包含可打印 ASCII 字符")
        }

        val secret = if (masterSecret != null) {
            if (masterSecret.size * 8 < Slip39Constants.MIN_STRENGTH_BITS) {
                throw Slip39Exception("主秘密长度至少为 ${Slip39Constants.MIN_STRENGTH_BITS} 位")
            }
            if (masterSecret.size % 2 != 0) {
                throw Slip39Exception("主秘密字节数必须为偶数")
            }
            masterSecret.copyOf()
        } else {
            if (masterSecretLengthBytes != 16 && masterSecretLengthBytes != 32) {
                throw Slip39Exception("随机主秘密长度只能为 16 或 32 字节")
            }
            ByteArray(masterSecretLengthBytes).also { random.nextBytes(it) }
        }

        val identifier = random.nextInt(1 shl Slip39Constants.ID_LENGTH_BITS)
        val encrypted = try {
            Slip39Cipher.encrypt(secret, passphrase, iterationExponent, identifier, extendable)
        } finally {
            secret.fill(0)
        }

        val groupShares = Slip39Shamir.splitSecret(groupThreshold, groups.size, encrypted, random)
        val mnemonics = ArrayList<String>()
        try {
            groups.forEachIndexed { groupIndex, spec ->
                val groupSecret = groupShares[groupIndex].data
                val memberShares = Slip39Shamir.splitSecret(spec.memberThreshold, spec.memberCount, groupSecret, random)
                for (memberShare in memberShares) {
                    val share = Share(
                        identifier = identifier,
                        extendable = extendable,
                        iterationExponent = iterationExponent,
                        groupIndex = groupIndex,
                        groupThreshold = groupThreshold,
                        groupCount = groups.size,
                        index = memberShare.x,
                        memberThreshold = spec.memberThreshold,
                        value = memberShare.data,
                    )
                    mnemonics += share.mnemonic()
                    memberShare.data.fill(0)
                }
            }
        } finally {
            groupShares.forEach { it.data.fill(0) }
            encrypted.fill(0)
        }
        return mnemonics
    }

    /**
     * 合并 SLIP-39 助记词恢复主秘密。
     *
     * 允许提供超过阈值的分片：按组索引与成员索引排序后，取所需的组与份数。
     * 返回的主秘密由调用方负责清零。
     */
    fun combine(mnemonics: List<String>, passphrase: ByteArray = ByteArray(0)): ByteArray {
        if (mnemonics.isEmpty()) {
            throw Slip39Exception("助记词列表不能为空")
        }
        val groups = decodeMnemonics(mnemonics)
        try {
            val params = groups.values.first().commonParameters()
            val usable = groups.entries
                .filter { it.value.size >= it.value.memberThreshold() }
                .sortedBy { it.key }
            if (usable.size < params.groupThreshold) {
                throw Slip39Exception("组数量不足：需要 ${params.groupThreshold} 组，实际 ${usable.size} 组可用")
            }

            val selected = usable.take(params.groupThreshold)
            val groupShares = ArrayList<RawShare>(selected.size)
            try {
                for ((groupIndex, group) in selected) {
                    val threshold = group.memberThreshold()
                    groupShares += RawShare(
                        groupIndex,
                        Slip39Shamir.recoverSecret(threshold, group.toRawShares().take(threshold)),
                    )
                }
                val ciphertext = Slip39Shamir.recoverSecret(params.groupThreshold, groupShares)
                try {
                    return Slip39Cipher.decrypt(
                        ciphertext,
                        passphrase,
                        params.iterationExponent,
                        params.identifier,
                        params.extendable,
                    )
                } finally {
                    ciphertext.fill(0)
                }
            } finally {
                groupShares.forEach { it.data.fill(0) }
            }
        } finally {
            groups.values.forEach { it.zeroize() }
        }
    }

    /**
     * 读取分片集合的元数据，不执行恢复。
     *
     * 用于导入时记录阈值与已提供份数；成员总数不在分片编码中，无法返回。
     */
    fun inspect(mnemonics: List<String>): Slip39ShareInfo {
        if (mnemonics.isEmpty()) {
            throw Slip39Exception("助记词列表不能为空")
        }
        val groups = decodeMnemonics(mnemonics)
        try {
            val params = groups.values.first().commonParameters()
            val infos = groups.entries.sortedBy { it.key }.map { (index, group) ->
                Slip39GroupInfo(
                    groupIndex = index,
                    memberThreshold = group.memberThreshold(),
                    provided = group.size,
                    maxMemberIndex = group.maxMemberIndex(),
                )
            }
            return Slip39ShareInfo(params.groupThreshold, params.groupCount, infos)
        } finally {
            groups.values.forEach { it.zeroize() }
        }
    }

    /** 校验单个助记词的长度、单词、填充与校验和。 */
    fun validate(mnemonic: String): Boolean = try {
        Share.fromMnemonic(mnemonic)
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun decodeMnemonics(mnemonics: List<String>): LinkedHashMap<Int, ShareGroup> {
        val groups = LinkedHashMap<Int, ShareGroup>()
        var common: ShareCommonParameters? = null
        for (mnemonic in mnemonics) {
            val share = Share.fromMnemonic(mnemonic)
            val params = share.commonParameters()
            if (common == null) {
                common = params
            } else if (common != params) {
                throw Slip39Exception("助记词不属于同一备份集合：备份标识、扩展标志、迭代指数、组阈值或组数量不一致")
            }
            groups.getOrPut(share.groupIndex) { ShareGroup() }.add(share)
        }
        return groups
    }
}

/** 同一 group 下的共享集合，按内容去重。 */
internal class ShareGroup {

    private val shares = LinkedHashMap<String, Share>()

    val size: Int
        get() = shares.size

    fun add(share: Share) {
        val existing = shares.values.firstOrNull()
        if (existing != null && existing.groupParameters() != share.groupParameters()) {
            throw Slip39Exception("同一组的助记词参数不一致：组成员阈值不同")
        }
        shares.putIfAbsent(share.contentKey(), share)
    }

    fun commonParameters(): ShareCommonParameters = shares.values.first().commonParameters()

    fun memberThreshold(): Int = shares.values.first().memberThreshold

    fun maxMemberIndex(): Int = shares.values.maxOf { it.index }

    fun toRawShares(): List<RawShare> =
        shares.values.sortedBy { it.index }.map { RawShare(it.index, it.value) }

    fun zeroize() {
        shares.values.forEach { it.value.fill(0) }
    }
}
