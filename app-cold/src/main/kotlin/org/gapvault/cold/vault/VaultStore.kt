package org.gapvault.cold.vault

import android.content.Context
import org.gapvault.cold.R
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Chain
import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.vault.BtcSingleSigProfile
import org.gapvault.core.vault.WalletProfile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/** 种子账户地址条目；index 为链默认路径下的地址索引。 */
data class SeedAccountEntry(
    val seedId: String,
    val chain: Chain,
    val index: Int,
    val address: String,
    val label: String,
    val note: String = "",
    val createdAt: Long = 0L
) {
    internal fun storageKey(): String = "$seedId|${chain.id}|$index"
}

/** 种子备份方式。 */
enum class BackupType {
    NORMAL,
    SHAMIR
}

/** 本机种子记录；助记词与分片以字节驻留，销毁时清零。 */
class SeedRecord(
    val id: String,
    val label: String,
    internal val words: ByteArray,
    val backupType: BackupType = BackupType.NORMAL,
    val shamirShares: List<ByteArray> = emptyList(),
    val shamirThreshold: Int = 0,
    val shamirTotal: Int = 0,
    val note: String = "",
    val createdAt: Long = 0L,
    /** BIP-39 第 25 词（可选）；以字节驻留，销毁时清零。 */
    internal val passphrase: ByteArray = ByteArray(0)
) : AutoCloseable {

    fun wordList(): List<String> =
        String(words, Charsets.UTF_8).split(' ').filter { it.isNotEmpty() }

    val wordCount: Int
        get() = words.count { it == ' '.code.toByte() } + 1

    /** 是否设置了 BIP-39 passphrase。 */
    val hasPassphrase: Boolean
        get() = passphrase.isNotEmpty()

    /** passphrase 文本；仅备份展示路径使用，不得持久化或写日志。 */
    fun passphraseText(): String = String(passphrase, Charsets.UTF_8)

    fun zeroize() {
        words.fill(0)
        passphrase.fill(0)
        shamirShares.forEach { it.fill(0) }
    }

    override fun close() = zeroize()
}

/** 导入的单链私钥；私钥以字节驻留，销毁时清零。 */
class KeyRecord(
    val id: String,
    val label: String,
    val chain: Chain,
    internal val secret: ByteArray,
    val note: String = "",
    val createdAt: Long = 0L
) : AutoCloseable {

    fun secretCopy(): ByteArray = secret.copyOf()

    fun zeroize() = secret.fill(0)

    override fun close() = zeroize()
}

/** 冷端签名记录；仅保存摘要，不含私钥或完整交易。 */
class SignatureRecord(
    val id: String,
    val chain: String,
    val walletLabel: String,
    val network: String,
    val txid: String,
    val timestamp: Long,
    val inputSat: Long?,
    val outputSat: Long,
    val feeSat: Long?,
    val warningNames: List<String>,
    val walletId: String = "",
    val networkKey: String = chain,
    val address: String = "",
    val txType: String = "",
    val targets: List<String> = emptyList(),
    val counterpartyLabel: String = "",
    val status: String = "signed"
)

/** 签名前的身份验证策略；至少启用一种方式。 */
data class AuthPolicy(
    val requireBiometric: Boolean = false,
    val requirePassword: Boolean = true
) {
    val valid: Boolean
        get() = requireBiometric || requirePassword
}

/** 地址标签的持久化键；kind 为 receive 或 change。 */
internal const val ADDRESS_KIND_RECEIVE = "receive"
internal const val ADDRESS_KIND_CHANGE = "change"

internal fun addressLabelKey(walletId: String, kind: String, index: Int): String =
    "$walletId|$kind|$index"

/** 加密载荷解出的内存结构。 */
internal data class VaultPayload(
    val seeds: List<SeedRecord>,
    val wallets: List<WalletProfile>,
    val records: List<SignatureRecord>,
    val authPolicy: AuthPolicy,
    val addressLabels: Map<String, String> = emptyMap(),
    val keys: List<KeyRecord> = emptyList(),
    val seedAccounts: Map<String, SeedAccountEntry> = emptyMap(),
    val addressNotes: Map<String, String> = emptyMap(),
    val btcAddressCounts: Map<String, Int> = emptyMap(),
    val seedAccountNext: Map<String, Int> = emptyMap(),
    val seedHiddenNetworks: Map<String, Set<String>> = emptyMap(),
    val singleSigProfiles: List<BtcSingleSigProfile> = emptyList()
)

/** 加密文件封装；除载荷外均为包装后的 DEK。 */
internal data class VaultEnvelope(
    val salt: ByteArray,
    val argon2: VaultCrypto.Argon2Params,
    val keystoreWrap: ByteArray,
    val passwordWrap: ByteArray,
    val payload: ByteArray
)

/**
 * 保险库文件读写。
 *
 * 格式：魔数、版本、KDF 参数、两路 DEK 包装、AES-GCM 载荷。
 */
internal object VaultStore {

    private const val FILE_NAME = "gapvault.vault"
    private const val FILE_VERSION = 1
    private val MAGIC = byteArrayOf('G'.code.toByte(), 'V'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())

    fun exists(context: Context): Boolean =
        file(context).exists() || backupFile(context).exists()

    fun write(context: Context, envelope: VaultEnvelope) {
        val bytes = encode(envelope)
        val target = file(context)
        val temp = File(target.parentFile, "$FILE_NAME.tmp")
        val backup = backupFile(context)
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            // 优先直接替换：Linux rename 原子覆盖，不存在旧文件先被移走的空档。
            if (!temp.renameTo(target)) {
                // 回退路径：旧文件改名保留，替换失败时还原。
                if (backup.exists()) backup.delete()
                if (target.exists() && !target.renameTo(backup)) {
                    throw IllegalStateException(context.getString(R.string.sess_vault_write_failed))
                }
                if (!temp.renameTo(target)) {
                    if (backup.exists()) {
                        backup.renameTo(target)
                    }
                    throw IllegalStateException(context.getString(R.string.sess_vault_write_failed))
                }
            }
            if (backup.exists()) backup.delete()
        } finally {
            bytes.fill(0)
            if (temp.exists()) temp.delete()
        }
    }

    fun read(context: Context): VaultEnvelope {
        val target = file(context)
        if (!target.exists()) {
            // 上次写入在替换前中断时，备份是唯一完整副本，直接恢复。
            val backup = backupFile(context)
            if (backup.exists()) backup.renameTo(target)
        }
        require(target.exists()) { "保险库不存在" }
        return decode(target.readBytes())
    }

    fun delete(context: Context) {
        val target = file(context)
        if (target.exists()) target.delete()
        val temp = File(target.parentFile, "$FILE_NAME.tmp")
        if (temp.exists()) temp.delete()
        val backup = backupFile(context)
        if (backup.exists()) backup.delete()
    }

    private fun file(context: Context): File =
        File(context.noBackupFilesDir, FILE_NAME)

    private fun backupFile(context: Context): File =
        File(context.noBackupFilesDir, "$FILE_NAME.bak")

    private fun DataOutputStream.writeBlob(value: ByteArray) {
        writeInt(value.size)
        write(value)
    }

    private fun DataInputStream.readBlob(limit: Int): ByteArray {
        val size = readInt()
        require(size in 0..limit) { "字段长度非法" }
        val bytes = ByteArray(size)
        readFully(bytes)
        return bytes
    }

    private fun encode(envelope: VaultEnvelope): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.write(MAGIC)
            out.writeByte(FILE_VERSION)
            out.writeBlob(envelope.salt)
            out.writeInt(envelope.argon2.iterations)
            out.writeInt(envelope.argon2.memoryKib)
            out.writeInt(envelope.argon2.parallelism)
            out.writeBlob(envelope.keystoreWrap)
            out.writeBlob(envelope.passwordWrap)
            out.writeBlob(envelope.payload)
        }
        return buffer.toByteArray()
    }

    private fun decode(bytes: ByteArray): VaultEnvelope {
        try {
            val input = DataInputStream(ByteArrayInputStream(bytes))
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            require(magic.contentEquals(MAGIC)) { "保险库魔数不匹配" }
            val version = input.readUnsignedByte()
            require(version == FILE_VERSION) { "不支持的保险库版本 $version" }
            val salt = input.readBlob(64)
            val iterations = input.readInt()
            val memoryKib = input.readInt()
            val parallelism = input.readInt()
            val keystoreWrap = input.readBlob(4096)
            val passwordWrap = input.readBlob(4096)
            val payload = input.readBlob(64 * 1024 * 1024)
            require(input.available() == 0) { "保险库尾部存在多余数据" }
            return VaultEnvelope(
                salt = salt,
                argon2 = VaultCrypto.Argon2Params(iterations, memoryKib, parallelism),
                keystoreWrap = keystoreWrap,
                passwordWrap = passwordWrap,
                payload = payload
            )
        } catch (error: IllegalArgumentException) {
            throw error
        } catch (error: Exception) {
            throw IllegalStateException("保险库文件损坏", error)
        }
    }
}

/** 载荷编解码；字段长度全部校验，防止损坏文件导致越界读取。 */
internal object VaultPayloadCodec {

    private const val VERSION = 14
    private const val MIN_VERSION = 1
    private const val MAX_ITEMS = 512
    private const val MAX_TEXT = 1 shl 20
    private const val MAX_SEED_ACCOUNT_INDEX = 100_000
    private const val MAX_BTC_ADDRESS_COUNT = 1000

    fun encode(
        seeds: List<SeedRecord>,
        wallets: List<WalletProfile>,
        records: List<SignatureRecord>,
        authPolicy: AuthPolicy,
        addressLabels: Map<String, String>,
        keys: List<KeyRecord> = emptyList(),
        seedAccounts: Map<String, SeedAccountEntry> = emptyMap(),
        addressNotes: Map<String, String> = emptyMap(),
        btcAddressCounts: Map<String, Int> = emptyMap(),
        seedAccountNext: Map<String, Int> = emptyMap(),
        seedHiddenNetworks: Map<String, Set<String>> = emptyMap(),
        singleSigProfiles: List<BtcSingleSigProfile> = emptyList()
    ): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeByte(VERSION)
            out.writeBoolean(authPolicy.requireBiometric)
            out.writeBoolean(authPolicy.requirePassword)
            out.writeInt(seeds.size)
            seeds.forEach { seed ->
                out.writeText(seed.id)
                out.writeText(seed.label)
                out.writeBlob(seed.words)
                out.writeText(seed.backupType.name)
                out.writeInt(seed.shamirThreshold)
                out.writeInt(seed.shamirTotal)
                out.writeInt(seed.shamirShares.size)
                seed.shamirShares.forEach { out.writeBlob(it) }
                out.writeText(seed.note)
                out.writeLong(seed.createdAt)
                out.writeBlob(seed.passphrase)
            }
            out.writeInt(wallets.size)
            wallets.forEach { wallet ->
                out.writeText(wallet.id)
                out.writeText(wallet.label)
                out.writeText(wallet.network.name)
                out.writeText(wallet.scriptType.name)
                out.writeByte(wallet.threshold)
                out.writeByte(wallet.localCosignerIndex)
                out.writeText(wallet.localSeedId)
                out.writeText(wallet.derivationPath)
                out.writeText(wallet.localFingerprint)
                out.writeInt(wallet.cosignerPublicKeys.size)
                wallet.cosignerPublicKeys.forEach { out.writeText(it) }
                out.writeText(wallet.note)
                out.writeLong(wallet.createdAt)
            }
            out.writeInt(records.size)
            records.forEach { record ->
                out.writeText(record.id)
                out.writeText(record.chain)
                out.writeText(record.walletLabel)
                out.writeText(record.network)
                out.writeText(record.txid)
                out.writeLong(record.timestamp)
                out.writeLong(record.inputSat ?: -1L)
                out.writeLong(record.outputSat)
                out.writeLong(record.feeSat ?: -1L)
                out.writeInt(record.warningNames.size)
                record.warningNames.forEach { out.writeText(it) }
                out.writeText(record.walletId)
                out.writeText(record.networkKey)
                out.writeText(record.address)
                out.writeText(record.txType)
                out.writeInt(record.targets.size)
                record.targets.forEach { out.writeText(it) }
                out.writeText(record.counterpartyLabel)
                out.writeText(record.status)
            }
            out.writeInt(addressLabels.size)
            addressLabels.forEach { (key, value) ->
                out.writeText(key)
                out.writeText(value)
            }
            out.writeInt(addressNotes.size)
            addressNotes.forEach { (key, value) ->
                out.writeText(key)
                out.writeText(value)
            }
            out.writeInt(keys.size)
            keys.forEach { key ->
                out.writeText(key.id)
                out.writeText(key.label)
                out.writeText(key.chain.id)
                out.writeBlob(key.secret)
                out.writeText(key.note)
                out.writeLong(key.createdAt)
            }
            out.writeInt(seedAccounts.size)
            seedAccounts.values.forEach { entry ->
                out.writeText(entry.seedId)
                out.writeText(entry.chain.id)
                out.writeInt(entry.index)
                out.writeText(entry.address)
                out.writeText(entry.label)
                out.writeText(entry.note)
                out.writeLong(entry.createdAt)
            }
            out.writeInt(btcAddressCounts.size)
            btcAddressCounts.forEach { (key, value) ->
                out.writeText(key)
                out.writeInt(value)
            }
            out.writeInt(seedAccountNext.size)
            seedAccountNext.forEach { (key, value) ->
                out.writeText(key)
                out.writeInt(value)
            }
            out.writeInt(seedHiddenNetworks.size)
            seedHiddenNetworks.forEach { (seedId, keys) ->
                out.writeText(seedId)
                out.writeInt(keys.size)
                keys.sorted().forEach { out.writeText(it) }
            }
            out.writeInt(singleSigProfiles.size)
            singleSigProfiles.forEach { profile ->
                out.writeText(profile.id)
                out.writeText(profile.label)
                out.writeText(profile.network.name)
                out.writeText(profile.addressType.name)
                out.writeInt(profile.account)
                out.writeText(profile.localSeedId)
                out.writeText(profile.fingerprint)
                out.writeText(profile.receiveDescriptor)
                out.writeText(profile.changeDescriptor)
                out.writeText(profile.note)
                out.writeLong(profile.createdAt)
            }
        }
        return buffer.toByteArray()
    }

    fun decode(bytes: ByteArray): VaultPayload {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val version = input.readUnsignedByte()
        require(version in MIN_VERSION..VERSION) { "不支持的载荷版本 $version" }

        val authPolicy = if (version >= 5) {
            AuthPolicy(
                requireBiometric = input.readBoolean(),
                requirePassword = input.readBoolean()
            ).also { require(it.valid) { "验证策略非法" } }
        } else {
            AuthPolicy()
        }

        val seedCount = input.readCount()
        val seeds = ArrayList<SeedRecord>(seedCount)
        repeat(seedCount) {
            val id = input.readText()
            val label = input.readText()
            val words = input.readBlob(1024)
            val backupType = if (version >= 4) {
                BackupType.valueOf(input.readText())
            } else {
                BackupType.NORMAL
            }
            val shamirThreshold = if (version >= 4) input.readInt() else 0
            val shamirTotal = if (version >= 4) input.readInt() else 0
            val shareCount = if (version >= 4) input.readCount() else 0
            val shares = List(shareCount) {
                if (version >= 9) {
                    input.readBlob(MAX_TEXT)
                } else {
                    input.readText().toByteArray(Charsets.UTF_8)
                }
            }
            val note = if (version >= 10) input.readText() else ""
            val createdAt = if (version >= 10) input.readLong() else 0L
            val passphrase = if (version >= 14) input.readBlob(MAX_TEXT) else ByteArray(0)
            seeds += SeedRecord(
                id = id,
                label = label,
                words = words,
                backupType = backupType,
                shamirShares = shares,
                shamirThreshold = shamirThreshold,
                shamirTotal = shamirTotal,
                note = note,
                createdAt = createdAt,
                passphrase = passphrase
            )
        }

        val walletCount = input.readCount()
        val wallets = ArrayList<WalletProfile>(walletCount)
        repeat(walletCount) {
            val id = input.readText()
            val label = input.readText()
            val network = BtcNetwork.valueOf(input.readText())
            val scriptType = ScriptType.valueOf(input.readText())
            val threshold = input.readUnsignedByte()
            val localIndex = input.readUnsignedByte()
            val localSeedId = input.readText()
            val derivationPath = input.readText()
            val localFingerprint = input.readText()
            val cosignerCount = input.readCount()
            val cosigners = List(cosignerCount) { input.readText() }
            val note = if (version >= 10) input.readText() else ""
            val createdAt = if (version >= 10) input.readLong() else 0L
            wallets += WalletProfile(
                id = id,
                label = label,
                network = network,
                scriptType = scriptType,
                threshold = threshold,
                cosignerPublicKeys = cosigners,
                localCosignerIndex = localIndex,
                localSeedId = localSeedId,
                derivationPath = derivationPath,
                localFingerprint = localFingerprint,
                note = note,
                createdAt = createdAt
            )
        }

        val records = ArrayList<SignatureRecord>()
        if (version >= 2) {
            val recordCount = input.readCount()
            repeat(recordCount) {
                val id = input.readText()
                val chain = if (version >= 3) input.readText() else "BTC"
                val walletLabel = input.readText()
                val network = input.readText()
                val txid = input.readText()
                val timestamp = input.readLong()
                val inputSat = input.readLong().takeIf { it >= 0 }
                val outputSat = input.readLong()
                val feeSat = input.readLong().takeIf { it >= 0 }
                val warningCount = input.readCount()
                val warnings = List(warningCount) { input.readText() }
                val walletId = if (version >= 11) input.readText() else ""
                val networkKey = if (version >= 11) input.readText() else chain
                val address = if (version >= 11) input.readText() else ""
                val txType = if (version >= 11) input.readText() else ""
                val targetCount = if (version >= 11) input.readCount() else 0
                val targets = List(targetCount) { input.readText() }
                val counterpartyLabel = if (version >= 11) input.readText() else ""
                val status = if (version >= 11) input.readText() else "signed"
                records += SignatureRecord(
                    id = id,
                    chain = chain,
                    walletLabel = walletLabel,
                    network = network,
                    txid = txid,
                    timestamp = timestamp,
                    inputSat = inputSat,
                    outputSat = outputSat,
                    feeSat = feeSat,
                    warningNames = warnings,
                    walletId = walletId,
                    networkKey = networkKey,
                    address = address,
                    txType = txType,
                    targets = targets,
                    counterpartyLabel = counterpartyLabel,
                    status = status
                )
            }
        }
        val addressLabels = LinkedHashMap<String, String>()
        if (version >= 6) {
            val labelCount = input.readCount()
            repeat(labelCount) {
                addressLabels[input.readText()] = input.readText()
            }
        }
        val addressNotes = LinkedHashMap<String, String>()
        if (version >= 10) {
            val noteCount = input.readCount()
            repeat(noteCount) {
                addressNotes[input.readText()] = input.readText()
            }
        }
        val keys = ArrayList<KeyRecord>()
        if (version >= 7) {
            val keyCount = input.readCount()
            repeat(keyCount) {
                val id = input.readText()
                val label = input.readText()
                val chain = Chain.fromId(input.readText())
                    ?: throw IllegalArgumentException("未知链")
                val secret = input.readBlob(64)
                require(chain.importable) { "该链不支持私钥导入" }
                require(secret.size == 32) { "私钥长度非法" }
                val note = if (version >= 10) input.readText() else ""
                val createdAt = if (version >= 10) input.readLong() else 0L
                keys += KeyRecord(id, label, chain, secret, note, createdAt)
            }
        }
        val seedAccounts = LinkedHashMap<String, SeedAccountEntry>()
        if (version >= 8) {
            val accountCount = input.readCount()
            repeat(accountCount) {
                val seedId = input.readText()
                val chain = Chain.fromId(input.readText())
                    ?: throw IllegalArgumentException("未知链")
                val index = input.readInt()
                require(index in 0..MAX_SEED_ACCOUNT_INDEX) { "种子地址索引非法" }
                val address = input.readText()
                val label = input.readText()
                require(seedId.length <= 64) { "种子 ID 非法" }
                require(address.length <= 128) { "地址过长" }
                require(label.length <= 64) { "标签过长" }
                val note = if (version >= 10) input.readText() else ""
                val createdAt = if (version >= 10) input.readLong() else 0L
                val entry = SeedAccountEntry(seedId, chain, index, address, label, note, createdAt)
                seedAccounts[entry.storageKey()] = entry
            }
        }
        val btcAddressCounts = LinkedHashMap<String, Int>()
        if (version >= 10) {
            val countEntries = input.readCount()
            repeat(countEntries) {
                val walletId = input.readText()
                val count = input.readInt()
                require(count in 1..MAX_BTC_ADDRESS_COUNT) { "BTC 地址数量非法" }
                btcAddressCounts[walletId] = count
            }
        }
        val seedAccountNext = LinkedHashMap<String, Int>()
        if (version >= 10) {
            val nextEntries = input.readCount()
            repeat(nextEntries) {
                val key = input.readText()
                val next = input.readInt()
                require(next in 0..MAX_SEED_ACCOUNT_INDEX + 1) { "地址索引状态非法" }
                seedAccountNext[key] = next
            }
        }
        val seedHiddenNetworks = LinkedHashMap<String, Set<String>>()
        if (version >= 12) {
            val hiddenEntries = input.readCount()
            repeat(hiddenEntries) {
                val seedId = input.readText()
                val keyCount = input.readCount()
                seedHiddenNetworks[seedId] = List(keyCount) { input.readText() }.toSet()
            }
        }
        val singleSigProfiles = ArrayList<BtcSingleSigProfile>()
        if (version >= 13) {
            val profileCount = input.readCount()
            repeat(profileCount) {
                val id = input.readText()
                val label = input.readText()
                val network = BtcNetwork.valueOf(input.readText())
                val addressType = BtcAddressType.valueOf(input.readText())
                val account = input.readInt()
                require(account >= 0) { "单签账户索引非法" }
                val localSeedId = input.readText()
                val fingerprint = input.readText()
                val receiveDescriptor = input.readText()
                val changeDescriptor = input.readText()
                val note = input.readText()
                val createdAt = input.readLong()
                singleSigProfiles += BtcSingleSigProfile(
                    id = id,
                    label = label,
                    network = network,
                    addressType = addressType,
                    account = account,
                    localSeedId = localSeedId,
                    fingerprint = fingerprint,
                    receiveDescriptor = receiveDescriptor,
                    changeDescriptor = changeDescriptor,
                    note = note,
                    createdAt = createdAt
                )
            }
        }
        require(input.available() == 0) { "载荷尾部存在多余数据" }
        return VaultPayload(
            seeds,
            wallets,
            records,
            authPolicy,
            addressLabels,
            keys,
            seedAccounts,
            addressNotes,
            btcAddressCounts,
            seedAccountNext,
            seedHiddenNetworks,
            singleSigProfiles
        )
    }

    private fun DataOutputStream.writeText(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
        bytes.fill(0)
    }

    private fun DataOutputStream.writeBlob(value: ByteArray) {
        writeInt(value.size)
        write(value)
    }

    private fun DataInputStream.readCount(): Int {
        val count = readInt()
        require(count in 0..MAX_ITEMS) { "条目数量非法" }
        return count
    }

    private fun DataInputStream.readText(): String {
        val bytes = readBlob(MAX_TEXT)
        try {
            return String(bytes, Charsets.UTF_8)
        } finally {
            bytes.fill(0)
        }
    }

    private fun DataInputStream.readBlob(limit: Int): ByteArray {
        val size = readInt()
        require(size in 0..limit) { "字段长度非法" }
        val bytes = ByteArray(size)
        readFully(bytes)
        return bytes
    }
}
