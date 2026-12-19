package org.gapvault.cold.vault

import android.content.Context
import org.gapvault.cold.R
import org.gapvault.cold.auth.AuthGrant
import org.gapvault.cold.auth.BiometricProof
import org.gapvault.cold.auth.PasswordProof
import org.gapvault.cold.auth.SensitiveAction
import org.gapvault.core.btc.BtcMultisigWallet
import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.BtcSingleSigWallet
import org.gapvault.core.backup.monero.MoneroMnemonic
import org.gapvault.core.monero.MoneroAddress
import org.gapvault.core.monero.MoneroNetwork
import org.gapvault.core.monero.MoneroSignedResult
import org.gapvault.core.monero.MoneroSigner
import org.gapvault.core.monero.MoneroSubaddress
import org.gapvault.core.monero.MoneroUnsignedReview
import org.gapvault.core.btc.CosignerKey
import org.gapvault.core.btc.MultisigDescriptor
import org.gapvault.core.btc.PsbtReview
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.backup.bip39.Bip39
import org.gapvault.core.backup.slip39.GroupSpec
import org.gapvault.core.backup.slip39.Slip39
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.core.chain.ChainAccountDeriver
import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.chain.Ed25519Key
import org.gapvault.core.chain.ImportedAccount
import org.gapvault.core.chain.ParsedPrivateKey
import org.gapvault.core.chain.PrivateKeyFormats
import org.gapvault.core.cosmos.CosmosTransaction
import org.gapvault.core.dapp.DappDecoder
import org.gapvault.core.dapp.DappRecognition
import org.gapvault.core.dapp.DappRequest
import org.gapvault.core.dapp.DappSignature
import org.gapvault.core.dapp.DappSignPayload
import org.gapvault.core.evm.EvmKey
import org.gapvault.core.evm.Keccak
import org.gapvault.core.evm.Secp256k1
import org.gapvault.core.network.NetworkCatalog
import org.gapvault.core.solana.SolanaTransaction
import org.gapvault.core.ton.TonAddress
import org.gapvault.core.ton.TonWalletV4R2
import org.gapvault.core.tron.TronRawTransaction
import org.gapvault.core.utxo.UtxoTransaction
import org.gapvault.core.xrp.XrpTransaction
import org.gapvault.core.vault.BtcDerivation
import org.gapvault.core.vault.BtcSingleSigProfile
import org.gapvault.core.vault.SeedMaterial
import org.gapvault.core.vault.WalletProfile
import java.io.File
import java.math.BigInteger
import java.nio.CharBuffer
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.AEADBadTagException

/**
 * 冷端保险库会话。
 *
 * 解锁后仅在内存持有 DEK、种子与钱包配置；锁定或销毁时清零种子并擦除 DEK。
 * 所有涉及密码学与文件的操作应在后台线程调用。
 */
class VaultSession(private val context: Context) : AutoCloseable {

    private var dek: ByteArray? = null
    private var envelope: VaultEnvelope? = null
    private val seedRecords = mutableListOf<SeedRecord>()
    private val walletProfiles = mutableListOf<WalletProfile>()
    private val singleSigProfiles = mutableListOf<BtcSingleSigProfile>()
    private val keyRecords = mutableListOf<KeyRecord>()
    private val signatureRecords = mutableListOf<SignatureRecord>()
    private val chainAccountCache = mutableMapOf<String, List<ChainAccount>>()
    private val addressLabels = mutableMapOf<String, String>()
    private val addressNotes = mutableMapOf<String, String>()
    private val btcAddressCounts = mutableMapOf<String, Int>()
    private val seedAccountNext = mutableMapOf<String, Int>()
    private val seedAccounts = mutableMapOf<String, SeedAccountEntry>()
    private val seedHiddenNetworks = mutableMapOf<String, MutableSet<String>>()
    private var authPolicy = AuthPolicy()
    private var moneroSigner: MoneroSigner? = null
    private var moneroPendingSet: ByteArray? = null

    val hasVault: Boolean
        get() = VaultStore.exists(context)

    val isUnlocked: Boolean
        get() = dek != null

    data class LocalKey(
        val seedId: String,
        val publicExpression: String,
        val fingerprint: String,
        val derivationPath: String
    )

    data class AddressEntry(val index: Int, val address: String)

    @Synchronized
    fun create(password: CharArray) {
        require(!hasVault) { context.getString(R.string.sess_vault_already_exists) }
        require(password.size >= MIN_PASSWORD_LENGTH) {
            context.getString(R.string.sess_password_too_short, MIN_PASSWORD_LENGTH)
        }

        val newDek = VaultCrypto.randomBytes(VaultCrypto.DEK_BYTES)
        val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES)
        val params = VaultCrypto.Argon2Params()
        try {
            val keystoreWrap = VaultCrypto.keystoreEncrypt(newDek)
            val passwordKey = derivePasswordKey(password, salt, params)
            val passwordWrap = try {
                VaultCrypto.aesGcmEncrypt(passwordKey, newDek)
            } finally {
                passwordKey.fill(0)
            }
            val payload = VaultPayloadCodec.encode(
                emptyList(), emptyList(), emptyList(), AuthPolicy(), emptyMap(), emptyList()
            )
            val payloadBlob = try {
                VaultCrypto.aesGcmEncrypt(newDek, payload)
            } finally {
                payload.fill(0)
            }
            val created = VaultEnvelope(salt, params, keystoreWrap, passwordWrap, payloadBlob)
            VaultStore.write(context, created)
            clearState()
            envelope = created
            dek = newDek
        } catch (error: Throwable) {
            newDek.fill(0)
            throw error
        }
    }

    @Synchronized
    fun unlockWithPassword(password: CharArray): Boolean {
        val stored = readEnvelope() ?: return false
        val passwordKey = try {
            derivePasswordKey(password, stored.salt, stored.argon2)
        } catch (error: Exception) {
            return false
        }
        val unwrapped = try {
            VaultCrypto.aesGcmDecrypt(passwordKey, stored.passwordWrap)
        } catch (error: AEADBadTagException) {
            return false
        } catch (error: IllegalArgumentException) {
            return false
        } finally {
            passwordKey.fill(0)
        }
        return load(stored, unwrapped)
    }

    @Synchronized
    fun unlockWithKeystore(proof: BiometricProof): Boolean {
        if (!proof.isFresh()) return false
        proof.consume()
        val stored = readEnvelope() ?: return false
        val unwrapped = try {
            VaultCrypto.keystoreDecrypt(stored.keystoreWrap)
        } catch (error: Exception) {
            return false
        }
        return load(stored, unwrapped)
    }

    /** 敏感操作前的口令复核；成功时签发短期密码凭证。 */
    @Synchronized
    fun verifyPassword(password: CharArray): PasswordProof? {
        val stored = envelope ?: readEnvelope() ?: return null
        val passwordKey = try {
            derivePasswordKey(password, stored.salt, stored.argon2)
        } catch (error: Exception) {
            return null
        }
        val unwrapped = try {
            VaultCrypto.aesGcmDecrypt(passwordKey, stored.passwordWrap)
        } catch (error: Exception) {
            return null
        } finally {
            passwordKey.fill(0)
        }
        unwrapped.fill(0)
        return PasswordProof.verified()
    }

    @Synchronized
    fun lock() = clearState()

    @Synchronized
    fun seeds(): List<SeedRecord> {
        requireUnlocked()
        return seedRecords.toList()
    }

    @Synchronized
    fun wallets(): List<WalletProfile> {
        requireUnlocked()
        return walletProfiles.toList()
    }

    @Synchronized
    fun singleSigWallets(): List<BtcSingleSigProfile> {
        requireUnlocked()
        return singleSigProfiles.toList()
    }

    @Synchronized
    fun records(): List<SignatureRecord> {
        requireUnlocked()
        return signatureRecords.toList()
    }

    @Synchronized
    fun authPolicy(): AuthPolicy {
        requireUnlocked()
        return authPolicy
    }

    /** 更新签名验证方式；调用方须先完成口令复核。 */
    @Synchronized
    fun updateAuthPolicy(policy: AuthPolicy) {
        requireUnlocked()
        require(policy.valid) { context.getString(R.string.sess_auth_policy_invalid) }
        authPolicy = policy
        save()
    }

    @Synchronized
    fun createSeed(
        label: String,
        wordCount: Int,
        backupType: BackupType = BackupType.NORMAL,
        shamirThreshold: Int = 2,
        shamirTotal: Int = 3,
        passphrase: CharArray = CharArray(0),
        entropyOverride: ByteArray? = null
    ): SeedRecord {
        requireUnlocked()
        val words: List<String>
        val shares: List<String>
        if (backupType == BackupType.SHAMIR) {
            require(wordCount == 24) { context.getString(R.string.sess_slip39_word_count) }
            require(shamirThreshold in 2..shamirTotal) { context.getString(R.string.sess_shamir_threshold_invalid) }
            require(shamirTotal in 2..16) { context.getString(R.string.sess_shamir_total_range) }
            val entropy = entropyOverride ?: Bip39.generateEntropy(24)
            try {
                words = Bip39.entropyToMnemonic(entropy)
                SeedMaterial.fromWords(words).close()
                shares = Slip39.generate(
                    groupThreshold = 1,
                    groups = listOf(GroupSpec(shamirThreshold, shamirTotal)),
                    masterSecret = entropy,
                    extendable = false
                )
            } finally {
                entropy.fill(0)
            }
        } else {
            val material = SeedMaterial.generate(wordCount)
            try {
                if (entropyOverride == null) {
                    words = material.words()
                } else {
                    // 用户熵与系统熵已混合，重建助记词
                    val phrase = Bip39.entropyToMnemonic(entropyOverride)
                    SeedMaterial.fromWords(phrase).close()
                    words = phrase
                }
            } finally {
                material.close()
            }
            shares = emptyList()
        }
        val record = SeedRecord(
            id = UUID.randomUUID().toString(),
            label = label.trim().ifBlank { context.getString(R.string.sess_default_seed_name, seedRecords.size + 1) },
            words = words.joinToString(" ").toByteArray(Charsets.UTF_8),
            backupType = backupType,
            shamirShares = shares.map { it.toByteArray(Charsets.UTF_8) },
            shamirThreshold = if (backupType == BackupType.SHAMIR) shamirThreshold else 0,
            shamirTotal = if (backupType == BackupType.SHAMIR) shamirTotal else 0,
            createdAt = System.currentTimeMillis(),
            passphrase = passphraseBytes(passphrase)
        )
        seedRecords += record
        save()
        return record
    }

    /** 从 SLIP-39 分片恢复种子；可提供超过阈值的分片。[totalShares] 仅用于展示。 */
    @Synchronized
    fun importShamirSeed(
        label: String,
        text: String,
        passphrase: CharArray = CharArray(0),
        bip39Passphrase: CharArray = CharArray(0),
        totalShares: Int? = null
    ): SeedRecord {
        requireUnlocked()
        val shares = text.split('\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        require(shares.size >= 2) { context.getString(R.string.sess_slip39_shares_min) }
        val info = Slip39.inspect(shares)
        val declaredTotal = totalShares ?: 0
        require(declaredTotal == 0 || declaredTotal in 2..16) {
            context.getString(R.string.sess_shamir_total_range)
        }
        val minimumTotal = maxOf(
            info.providedShares,
            info.groups.maxOf { it.memberThreshold },
            info.groupThreshold
        )
        require(declaredTotal == 0 || declaredTotal >= minimumTotal) {
            context.getString(R.string.sess_shamir_total_too_small)
        }
        val slip39Passphrase = passwordBytes(passphrase)
        val entropy = try {
            Slip39.combine(shares, slip39Passphrase)
        } finally {
            slip39Passphrase.fill(0)
        }
        try {
            val words = Bip39.entropyToMnemonic(entropy)
            SeedMaterial.fromWords(words).close()
            val record = SeedRecord(
                id = UUID.randomUUID().toString(),
                label = label.trim().ifBlank {
                    context.getString(R.string.sess_default_shamir_seed_name, seedRecords.size + 1)
                },
                words = words.joinToString(" ").toByteArray(Charsets.UTF_8),
                backupType = BackupType.SHAMIR,
                shamirShares = shares.map { it.toByteArray(Charsets.UTF_8) },
                // 单组备份记录成员阈值；多组备份记录组阈值。总份数不在分片中，未填写时留空。
                shamirThreshold = if (info.isSingleGroup) info.memberThreshold else info.groupThreshold,
                shamirTotal = declaredTotal,
                createdAt = System.currentTimeMillis(),
                passphrase = passphraseBytes(bip39Passphrase)
            )
            seedRecords += record
            save()
            return record
        } finally {
            entropy.fill(0)
        }
    }

    @Synchronized
    fun importSeed(label: String, text: String, passphrase: CharArray = CharArray(0)): SeedRecord {
        requireUnlocked()
        val material = SeedMaterial.fromText(text)
        try {
            val words = material.words()
            val record = SeedRecord(
                id = UUID.randomUUID().toString(),
            label = label.trim().ifBlank { context.getString(R.string.sess_default_seed_name, seedRecords.size + 1) },
            words = words.joinToString(" ").toByteArray(Charsets.UTF_8),
            createdAt = System.currentTimeMillis(),
            passphrase = passphraseBytes(passphrase)
            )
            seedRecords += record
            // 导入即派生各链默认地址（index 0），钱包列表与导出立即可用。
            val created = mutableListOf<SeedAccountEntry>()
            val nextKeys = mutableListOf<String>()
            try {
                Chain.derivableChains.forEach { chain ->
                    created += deriveAndStoreSeedAccount(record, chain, forcedIndex = 0)
                    nextKeys += "${record.id}|${chain.id}"
                }
                save()
            } catch (error: Throwable) {
                created.forEach { seedAccounts.remove(it.storageKey()) }
                nextKeys.forEach { seedAccountNext.remove(it) }
                seedRecords.remove(record)
                record.zeroize()
                throw error
            }
            return record
        } finally {
            material.close()
        }
    }

    @Synchronized
    fun deleteSeed(id: String, grant: AuthGrant) {
        requireUnlocked()
        grant.consume(SensitiveAction.DELETE_SEED)
        check(
            walletProfiles.none { it.localSeedId == id } &&
                singleSigProfiles.none { it.localSeedId == id }
        ) { context.getString(R.string.sess_seed_in_use) }
        val record = seedRecords.firstOrNull { it.id == id } ?: return
        seedRecords.remove(record)
        record.zeroize()
        seedAccounts.keys.removeAll { it.startsWith("$id|") }
        seedAccountNext.keys.removeAll { it.startsWith("$id|") }
        chainAccountCache.remove(id)
        save()
    }

    /** 修改助记词钱包名称与备注。 */
    @Synchronized
    fun renameSeed(id: String, label: String, note: String) {
        requireUnlocked()
        val record = seedRecords.firstOrNull { it.id == id } ?: return
        val normalizedLabel = label.trim()
        val normalizedNote = note.trim()
        require(normalizedLabel.length <= 64) { context.getString(R.string.sess_label_too_long) }
        require(normalizedNote.length <= 200) { context.getString(R.string.sess_note_too_long) }
        val index = seedRecords.indexOf(record)
        seedRecords[index] = SeedRecord(
            id = record.id,
            label = normalizedLabel.ifBlank { context.getString(R.string.sess_default_seed_name, index + 1) },
            words = record.words,
            backupType = record.backupType,
            shamirShares = record.shamirShares,
            shamirThreshold = record.shamirThreshold,
            shamirTotal = record.shamirTotal,
            note = normalizedNote,
            createdAt = record.createdAt,
            passphrase = record.passphrase
        )
        chainAccountCache.remove(id)
        save()
    }

    @Synchronized
    fun deleteWallet(id: String, grant: AuthGrant) {
        requireUnlocked()
        grant.consume(SensitiveAction.DELETE_WALLET)
        walletProfiles.removeAll { it.id == id }
        addressLabels.keys.removeAll { it.startsWith("$id|") }
        addressNotes.keys.removeAll { it.startsWith("$id|") }
        btcAddressCounts.remove(id)
        save()
    }

    /** 创建 BTC 单签钱包；界面当前仅提供主网。 */
    @Synchronized
    fun createSingleSigWallet(
        label: String,
        seedId: String,
        addressType: BtcAddressType,
        network: BtcNetwork = BtcNetwork.MAINNET,
        account: Int = 0
    ): BtcSingleSigProfile {
        requireUnlocked()
        val seed = seedRecords.firstOrNull { it.id == seedId }
            ?: error(context.getString(R.string.sess_seed_not_found))
        val material = SeedMaterial.fromWords(seed.wordList(), seed.passphraseText())
        try {
            val receive = BtcSingleSigWallet.descriptor(
                material, network, addressType, account, withSecret = false, change = false
            )
            val change = BtcSingleSigWallet.descriptor(
                material, network, addressType, account, withSecret = false, change = true
            )
            val profile = BtcSingleSigProfile(
                id = UUID.randomUUID().toString(),
                label = label.trim().ifBlank {
                    context.getString(
                        R.string.sess_default_single_sig_name,
                        singleSigProfiles.size + 1
                    )
                },
                network = network,
                addressType = addressType,
                account = account,
                localSeedId = seedId,
                fingerprint = material.fingerprint(network),
                receiveDescriptor = receive,
                changeDescriptor = change,
                createdAt = System.currentTimeMillis()
            )
            singleSigProfiles += profile
            save()
            return profile
        } finally {
            material.close()
        }
    }

    @Synchronized
    fun renameSingleSigWallet(id: String, label: String, note: String = "") {
        requireUnlocked()
        val index = singleSigProfiles.indexOfFirst { it.id == id }
        if (index < 0) return
        val current = singleSigProfiles[index]
        val normalizedLabel = label.trim()
        val normalizedNote = note.trim()
        require(normalizedLabel.length <= 64) { context.getString(R.string.sess_label_too_long) }
        require(normalizedNote.length <= 200) { context.getString(R.string.sess_note_too_long) }
        singleSigProfiles[index] = current.copy(
            label = normalizedLabel.ifBlank {
                context.getString(R.string.sess_default_single_sig_name, index + 1)
            },
            note = normalizedNote
        )
        save()
    }

    @Synchronized
    fun deleteSingleSigWallet(id: String, grant: AuthGrant) {
        requireUnlocked()
        grant.consume(SensitiveAction.DELETE_WALLET)
        singleSigProfiles.removeAll { it.id == id }
        addressLabels.keys.removeAll { it.startsWith("$id|") }
        addressNotes.keys.removeAll { it.startsWith("$id|") }
        btcAddressCounts.remove(id)
        save()
    }

    @Synchronized
    fun singleSigNote(id: String): String {
        requireUnlocked()
        return singleSigProfiles.firstOrNull { it.id == id }?.note.orEmpty()
    }

    /** 保存单签地址名称与备注；空白名称删除自定义名称。 */
    @Synchronized
    fun renameSingleSigAddress(
        profileId: String,
        index: Int,
        label: String,
        note: String
    ) {
        requireUnlocked()
        require(index in 0..MAX_ADDRESS_INDEX) {
            context.getString(R.string.sess_address_index_invalid)
        }
        require(singleSigProfiles.any { it.id == profileId }) {
            context.getString(R.string.sess_single_sig_not_found)
        }
        val normalizedLabel = label.trim()
        val normalizedNote = note.trim()
        require(normalizedLabel.length <= 64) { context.getString(R.string.sess_label_too_long) }
        require(normalizedNote.length <= 200) { context.getString(R.string.sess_note_too_long) }
        val key = addressLabelKey(profileId, ADDRESS_KIND_RECEIVE, index)
        if (normalizedLabel.isEmpty()) addressLabels.remove(key) else addressLabels[key] = normalizedLabel
        if (normalizedNote.isEmpty()) addressNotes.remove(key) else addressNotes[key] = normalizedNote
        save()
    }

    @Synchronized
    fun singleSigCreatedAt(id: String): Long {
        requireUnlocked()
        return singleSigProfiles.firstOrNull { it.id == id }?.createdAt ?: 0L
    }

    @Synchronized
    fun singleSigReceiveAddress(profile: BtcSingleSigProfile, index: Int): String =
        singleSigAddress(profile, index, change = false)

    @Synchronized
    fun singleSigChangeAddress(profile: BtcSingleSigProfile, index: Int): String =
        singleSigAddress(profile, index, change = true)

    private fun singleSigAddress(profile: BtcSingleSigProfile, index: Int, change: Boolean): String {
        requireUnlocked()
        require(index in 0..MAX_ADDRESS_INDEX) { context.getString(R.string.sess_address_index_invalid) }
        val seed = seedRecords.firstOrNull { it.id == profile.localSeedId }
            ?: error(context.getString(R.string.sess_seed_not_found))
        return SeedMaterial.fromWords(seed.wordList(), seed.passphraseText()).use { material ->
            BtcSingleSigWallet.create(
                material,
                profile.network,
                profile.addressType,
                profile.account
            ).use { wallet ->
                if (change) wallet.changeAddress(index) else wallet.receiveAddress(index)
            }
        }
    }

    @Synchronized
    fun singleSigAddressCount(id: String): Int {
        requireUnlocked()
        require(singleSigProfiles.any { it.id == id }) {
            context.getString(R.string.sess_single_sig_not_found)
        }
        return btcAddressCounts[id] ?: 1
    }

    @Synchronized
    fun addSingleSigAddress(id: String): Int {
        requireUnlocked()
        require(singleSigProfiles.any { it.id == id }) {
            context.getString(R.string.sess_single_sig_not_found)
        }
        val next = singleSigAddressCount(id)
        require(next <= MAX_ADDRESS_INDEX) { context.getString(R.string.sess_address_index_limit) }
        val previous = btcAddressCounts[id]
        btcAddressCounts[id] = next + 1
        try {
            save()
        } catch (error: Throwable) {
            if (previous == null) btcAddressCounts.remove(id) else btcAddressCounts[id] = previous
            throw error
        }
        return next
    }

    @Synchronized
    fun reviewSingleSig(profile: BtcSingleSigProfile, psbtBase64: String): PsbtReview {
        requireUnlocked()
        val seed = seedRecords.firstOrNull { it.id == profile.localSeedId }
            ?: error(context.getString(R.string.sess_seed_not_found))
        return SeedMaterial.fromWords(seed.wordList(), seed.passphraseText()).use { material ->
            BtcSingleSigWallet.create(
                material,
                profile.network,
                profile.addressType,
                profile.account
            ).use { it.review(psbtBase64) }
        }
    }

    /** 用单签种子签署 PSBT；签名后记录仅保存摘要。 */
    @Synchronized
    fun signSingleSig(
        profile: BtcSingleSigProfile,
        psbtBase64: String,
        acknowledgeRisks: Boolean
    ): String {
        requireUnlocked()
        val seed = seedRecords.firstOrNull { it.id == profile.localSeedId }
            ?: error(context.getString(R.string.sess_seed_not_found))
        return SeedMaterial.fromWords(seed.wordList(), seed.passphraseText()).use { material ->
            BtcSingleSigWallet.create(
                material,
                profile.network,
                profile.addressType,
                profile.account,
                withSecret = true
            ).use { wallet ->
                val review = wallet.review(psbtBase64)
                val signed = wallet.sign(psbtBase64, acknowledgeRisks)
                signatureRecords.add(
                    0,
                    SignatureRecord(
                        id = UUID.randomUUID().toString(),
                        chain = "BTC",
                        walletLabel = profile.label,
                        network = profile.network.name,
                        txid = review.txid,
                        timestamp = System.currentTimeMillis(),
                        inputSat = review.totalInputSat,
                        outputSat = review.totalOutputSat,
                        feeSat = review.feeSat,
                        warningNames = review.warnings.map { it.name },
                        walletId = profile.id,
                        networkKey = "BTC:${profile.network.name}",
                        address = wallet.receiveAddress(0),
                        txType = "PSBT-SINGLE",
                        targets = review.outputs.filterNot { it.isChange }.mapNotNull { it.address },
                        status = "signed"
                    )
                )
                while (signatureRecords.size > MAX_RECORDS) {
                    signatureRecords.removeAt(signatureRecords.size - 1)
                }
                save()
                signed
            }
        }
    }

    /** 按助记词派生全部可派生链账户。 */
    @Synchronized
    fun chainAccounts(seedId: String): List<ChainAccount> {
        requireUnlocked()
        return chainAccountCache.getOrPut(seedId) {
            val seed = seedRecords.firstOrNull { it.id == seedId } ?: error(context.getString(R.string.sess_seed_not_found))
            ChainAccountDeriver.deriveAll(seed.wordList(), passphrase = seed.passphraseText())
        }
    }

    /** 导入指定链私钥；返回只含地址的账户视图。 */
    @Synchronized
    fun importPrivateKey(label: String, chain: Chain, text: String): ImportedAccount {
        requireUnlocked()
        require(chain.importable) { context.getString(R.string.sess_chain_import_unsupported, chain.displayName) }
        val parsed = PrivateKeyFormats.parse(chain, text)
        try {
            val account = ChainAccountDeriver.fromPrivateKey(parsed)
            require(keyRecords.none { record ->
                importedAccount(record)?.address == account.address
            }) { context.getString(R.string.sess_address_already_imported) }
            val record = KeyRecord(
                id = UUID.randomUUID().toString(),
                label = label.trim().ifBlank {
                    context.getString(R.string.sess_default_key_name, chain.displayName, keyRecords.size + 1)
                },
                chain = chain,
                secret = parsed.secret(),
                createdAt = System.currentTimeMillis()
            )
            keyRecords += record
            save()
            return ImportedAccount(record.id, record.label, account)
        } finally {
            parsed.close()
        }
    }

    @Synchronized
    fun deletePrivateKey(id: String, grant: AuthGrant) {
        requireUnlocked()
        grant.consume(SensitiveAction.DELETE_PRIVATE_KEY)
        val record = keyRecords.firstOrNull { it.id == id } ?: return
        keyRecords.remove(record)
        record.zeroize()
        save()
    }

    /** 导入私钥的私钥十六进制备份；仅由敏感操作界面调用。 */
    @Synchronized
    fun privateKeyBackup(id: String, grant: AuthGrant): String {
        requireUnlocked()
        grant.consume(SensitiveAction.EXPORT_PRIVATE_KEY)
        val record = keyRecords.firstOrNull { it.id == id } ?: error(context.getString(R.string.sess_key_not_found))
        val secret = record.secretCopy()
        try {
            return hex(secret)
        } finally {
            secret.fill(0)
        }
    }

    @Synchronized
    fun importedAccounts(): List<ImportedAccount> {
        requireUnlocked()
        return keyRecords.mapNotNull { record ->
            importedAccount(record)?.let { account ->
                ImportedAccount(record.id, record.label, account)
            }
        }
    }

    @Synchronized
    fun addressLabels(): Map<String, String> {
        requireUnlocked()
        return addressLabels.toMap()
    }

    /** 某种子某链已保存的派生地址，按索引升序。 */
    @Synchronized
    fun seedAccountList(seedId: String, chain: Chain): List<SeedAccountEntry> {
        requireUnlocked()
        return seedAccounts.values
            .filter { it.seedId == seedId && it.chain == chain }
            .sortedBy { it.index }
            .map { entry ->
                // 旧版本缓存了错误的 FIL / CKB 编码。按原索引核对，下一次保存时写回。
                if ((chain == Chain.FILECOIN && entry.address.length == 42) ||
                    (chain == Chain.CKB && entry.address.length == 46)
                ) {
                    val derived = deriveSeedAccount(seedId, chain, entry.index)
                    val updated = ChainAddresses.upgradeLegacyAddress(derived.copy(address = entry.address))
                    if (updated.address == derived.address) {
                        val corrected = entry.copy(address = derived.address)
                        seedAccounts[entry.storageKey()] = corrected
                        return@map corrected
                    }
                }
                entry
            }
    }

    /** 按链默认路径派生指定索引地址；不落盘，用于详情页预览。 */
    @Synchronized
    fun deriveSeedAccount(seedId: String, chain: Chain, index: Int): ChainAccount {
        requireUnlocked()
        val seed = seedRecords.firstOrNull { it.id == seedId } ?: error(context.getString(R.string.sess_seed_not_found))
        require(chain.derivable) { context.getString(R.string.sess_chain_derive_unsupported, chain.displayName) }
        return ChainAccountDeriver.deriveAtIndex(seed.wordList(), chain, index, seed.passphraseText())
    }

    /** 派生下一地址索引并保存；该种子该链无记录时从 0 开始。 */
    @Synchronized
    fun addSeedAccount(seedId: String, chain: Chain): SeedAccountEntry {
        requireUnlocked()
        val seed = seedRecords.firstOrNull { it.id == seedId } ?: error(context.getString(R.string.sess_seed_not_found))
        require(chain.derivable) { context.getString(R.string.sess_chain_derive_unsupported, chain.displayName) }
        val nextKey = "$seedId|${chain.id}"
        val previousNext = seedAccountNext[nextKey]
        val entry = deriveAndStoreSeedAccount(seed, chain)
        try {
            save()
        } catch (error: Throwable) {
            seedAccounts.remove(entry.storageKey())
            if (previousNext == null) seedAccountNext.remove(nextKey) else seedAccountNext[nextKey] = previousNext
            throw error
        }
        return entry
    }

    /** 派生并暂存一条种子账户；[forcedIndex] 用于导入时的默认地址 0，落盘由调用方负责。 */
    private fun deriveAndStoreSeedAccount(
        seed: SeedRecord,
        chain: Chain,
        forcedIndex: Int? = null
    ): SeedAccountEntry {
        val nextKey = "${seed.id}|${chain.id}"
        val savedNext = seedAccounts.values
            .filter { it.seedId == seed.id && it.chain == chain }
            .maxOfOrNull { it.index }?.plus(1) ?: 0
        val nextIndex = forcedIndex ?: maxOf(seedAccountNext[nextKey] ?: 0, savedNext)
        require(nextIndex <= 100_000) { context.getString(R.string.sess_address_index_limit) }
        val account = ChainAccountDeriver.deriveAtIndex(
            seed.wordList(), chain, nextIndex, seed.passphraseText()
        )
        val entry = SeedAccountEntry(
            seed.id,
            chain,
            nextIndex,
            account.address,
            "",
            createdAt = System.currentTimeMillis()
        )
        seedAccounts[entry.storageKey()] = entry
        seedAccountNext[nextKey] = nextIndex + 1
        return entry
    }

    /** 保存种子地址名称与备注；空白名称删除自定义名称。 */
    @Synchronized
    fun renameSeedAccount(
        seedId: String,
        chain: Chain,
        index: Int,
        label: String,
        note: String
    ) {
        requireUnlocked()
        val key = SeedAccountEntry(seedId, chain, index, "", "").storageKey()
        val entry = seedAccounts[key] ?: return
        val normalizedLabel = label.trim()
        val normalizedNote = note.trim()
        require(normalizedLabel.length <= 64) { context.getString(R.string.sess_label_too_long) }
        require(normalizedNote.length <= 200) { context.getString(R.string.sess_note_too_long) }
        seedAccounts[key] = entry.copy(label = normalizedLabel, note = normalizedNote)
        save()
    }

    @Synchronized
    fun removeSeedAccount(seedId: String, chain: Chain, index: Int, grant: AuthGrant) {
        requireUnlocked()
        grant.consume(SensitiveAction.DELETE_ADDRESS)
        val key = SeedAccountEntry(seedId, chain, index, "", "").storageKey()
        seedAccounts.remove(key)
        save()
    }

    /** 该助记词在钱包中心隐藏的网络。 */
    @Synchronized
    fun hiddenNetworks(seedId: String): Set<String> {
        requireUnlocked()
        return seedHiddenNetworks[seedId]?.toSet().orEmpty()
    }

    /** 更新该助记词隐藏的网络；仅影响展示。 */
    @Synchronized
    fun updateHiddenNetworks(seedId: String, keys: Set<String>) {
        requireUnlocked()
        require(seedRecords.any { it.id == seedId }) {
            context.getString(R.string.sess_seed_not_found)
        }
        val valid = keys.filter { NetworkCatalog.byKey(it) != null }.toSet()
        if (valid.isEmpty()) {
            seedHiddenNetworks.remove(seedId)
        } else {
            seedHiddenNetworks[seedId] = valid.toMutableSet()
        }
        save()
    }

    /** 修改导入私钥钱包名称与备注；空白名称使用默认命名。 */
    @Synchronized
    fun renamePrivateKey(id: String, label: String, note: String = "") {
        requireUnlocked()
        val record = keyRecords.firstOrNull { it.id == id } ?: return
        val normalizedLabel = label.trim()
        val normalizedNote = note.trim()
        require(normalizedLabel.length <= 64) { context.getString(R.string.sess_label_too_long) }
        require(normalizedNote.length <= 200) { context.getString(R.string.sess_note_too_long) }
        val index = keyRecords.indexOf(record)
        val replacement = KeyRecord(
            record.id,
            normalizedLabel.ifBlank {
                context.getString(R.string.sess_default_key_name, record.chain.displayName, keyRecords.size + 1)
            },
            record.chain,
            record.secret,
            note = normalizedNote,
            createdAt = record.createdAt
        )
        keyRecords[index] = replacement
        save()
    }

    /** 修改 BTC 多签钱包名称与备注。 */
    @Synchronized
    fun renameWallet(id: String, label: String, note: String) {
        requireUnlocked()
        val record = walletProfiles.firstOrNull { it.id == id } ?: return
        val normalizedLabel = label.trim()
        val normalizedNote = note.trim()
        require(normalizedLabel.length <= 64) { context.getString(R.string.sess_label_too_long) }
        require(normalizedNote.length <= 200) { context.getString(R.string.sess_note_too_long) }
        val index = walletProfiles.indexOf(record)
        walletProfiles[index] = record.copy(
            label = normalizedLabel.ifBlank { context.getString(R.string.sess_default_wallet_name, index + 1) },
            note = normalizedNote
        )
        save()
    }

    /** BTC 收款地址数量；地址 0 始终已管理。 */
    @Synchronized
    fun btcAddressCount(walletId: String): Int {
        requireUnlocked()
        return (btcAddressCounts[walletId] ?: 1).coerceAtLeast(1)
    }

    /** 记录下一个 BTC 收款地址，返回新索引。 */
    @Synchronized
    fun addBtcAddress(walletId: String): Int {
        requireUnlocked()
        require(walletProfiles.any { it.id == walletId }) { context.getString(R.string.sess_wallet_not_found) }
        val next = btcAddressCount(walletId)
        require(next <= MAX_ADDRESS_INDEX) { context.getString(R.string.sess_address_index_limit) }
        val previous = btcAddressCounts[walletId]
        btcAddressCounts[walletId] = next + 1
        try {
            save()
        } catch (error: Throwable) {
            if (previous == null) btcAddressCounts.remove(walletId) else btcAddressCounts[walletId] = previous
            throw error
        }
        return next
    }

    @Synchronized
    fun keyNote(id: String): String {
        requireUnlocked()
        return keyRecords.firstOrNull { it.id == id }?.note.orEmpty()
    }

    @Synchronized
    fun keyCreatedAt(id: String): Long {
        requireUnlocked()
        return keyRecords.firstOrNull { it.id == id }?.createdAt ?: 0L
    }

    /** 助记词备份词；仅由双因素授权后的界面调用。 */
    @Synchronized
    fun seedBackupWords(id: String, grant: AuthGrant): List<String> {
        requireUnlocked()
        grant.consume(SensitiveAction.EXPORT_SEED)
        val record = seedRecords.firstOrNull { it.id == id }
            ?: error(context.getString(R.string.sess_seed_not_found))
        return record.wordList()
    }

    /** BIP-39 passphrase 文本；仅由双因素授权后的备份界面展示。 */
    @Synchronized
    fun seedPassphrase(id: String, grant: AuthGrant): String {
        requireUnlocked()
        grant.consume(SensitiveAction.EXPORT_SEED)
        val record = seedRecords.firstOrNull { it.id == id }
            ?: error(context.getString(R.string.sess_seed_not_found))
        return record.passphraseText()
    }

    /** SLIP-39 分片内容；仅由双因素授权后的界面调用。 */
    @Synchronized
    fun shamirBackupShares(id: String, grant: AuthGrant): List<String> {
        requireUnlocked()
        grant.consume(SensitiveAction.EXPORT_SEED)
        val record = seedRecords.firstOrNull { it.id == id }
            ?: error(context.getString(R.string.sess_seed_not_found))
        return record.shamirShares.map { String(it, Charsets.UTF_8) }
    }

    /** Monero 私钥的官方 25 词备份词；仅展示层调用，展示前须二次认证确认。 */
    @Synchronized
    fun moneroBackupWords(id: String, grant: AuthGrant): List<String> {
        requireUnlocked()
        grant.consume(SensitiveAction.EXPORT_PRIVATE_KEY)
        val record = keyRecords.firstOrNull { it.id == id } ?: error(context.getString(R.string.sess_key_not_found))
        require(record.chain == Chain.XMR) { context.getString(R.string.sess_monero_only) }
        val spendKey = record.secretCopy()
        try {
            return MoneroMnemonic.encode(spendKey)
        } finally {
            spendKey.fill(0)
        }
    }

    /** Monero 收款子地址；账户/索引 0/0 即主地址，派生不产生签名能力。 */
    @Synchronized
    fun moneroSubaddress(id: String, major: Int, minor: Int): String {
        requireUnlocked()
        val record = keyRecords.firstOrNull { it.id == id } ?: error(context.getString(R.string.sess_key_not_found))
        require(record.chain == Chain.XMR) { context.getString(R.string.sess_monero_only) }
        val spendKey = record.secretCopy()
        return try {
            MoneroSubaddress.fromSpendKey(spendKey, MoneroNetwork.MAINNET, major, minor).address
        } finally {
            spendKey.fill(0)
        }
    }

    /** Monero view 私钥（hex）；用于在观察端或官方钱包创建 view-only 钱包。 */
    @Synchronized
    fun moneroViewKeyHex(id: String, grant: AuthGrant): String {
        requireUnlocked()
        grant.consume(SensitiveAction.EXPORT_PRIVATE_KEY)
        val record = keyRecords.firstOrNull { it.id == id } ?: error(context.getString(R.string.sess_key_not_found))
        require(record.chain == Chain.XMR) { context.getString(R.string.sess_monero_only) }
        val spendKey = record.secretCopy()
        val viewKey = try {
            ChainAddresses.moneroViewKey(spendKey)
        } finally {
            spendKey.fill(0)
        }
        return try {
            viewKey.joinToString("") { "%02x".format(it) }
        } finally {
            viewKey.fill(0)
        }
    }

    /**
     * 准备 Monero 离线签名：按请求地址匹配本机 XMR 私钥，创建临时 wallet2 并解析交易集。
     *
     * 交易集原样保留，签名阶段不接受新数据，避免核对内容被替换。
     */
    @Synchronized
    fun prepareMoneroSign(addressText: String, unsignedSet: ByteArray): MoneroUnsignedReview {
        requireUnlocked()
        cancelMoneroSign()
        require(MoneroAddress.isValid(addressText, MoneroNetwork.MAINNET)) {
            context.getString(R.string.sess_monero_address_invalid)
        }
        val record = keyRecords.firstOrNull { record ->
            record.chain == Chain.XMR && moneroAddressOf(record) == addressText
        } ?: error(context.getString(R.string.sess_monero_wallet_not_found))
        val spendKey = record.secretCopy()
        val password = VaultCrypto.randomBytes(32)
        val workDir = File(context.cacheDir, "monero-sign").apply { mkdirs() }
        workDir.listFiles()?.forEach { it.delete() }
        try {
            val signer = MoneroSigner.fromSpendKey(
                MoneroNetwork.MAINNET, spendKey, password, workDir.absolutePath
            )
            val review = try {
                signer.review(unsignedSet)
            } catch (error: Throwable) {
                signer.close()
                throw error
            }
            moneroSigner = signer
            moneroPendingSet = unsignedSet.copyOf()
            return review
        } finally {
            spendKey.fill(0)
            password.fill(0)
        }
    }

    /** 使用已核对的交易集签名；调用前必须完成二次认证。 */
    @Synchronized
    fun signMonero(acknowledgeRisks: Boolean): MoneroSignedResult {
        requireUnlocked()
        require(acknowledgeRisks) { context.getString(R.string.sess_monero_risk_unconfirmed) }
        val signer = moneroSigner ?: error(context.getString(R.string.sess_monero_not_prepared))
        val unsignedSet = moneroPendingSet ?: error(context.getString(R.string.sess_monero_not_prepared))
        return try {
            signer.sign(unsignedSet)
        } finally {
            cancelMoneroSign()
        }
    }

    @Synchronized
    fun cancelMoneroSign() {
        moneroSigner?.close()
        moneroSigner = null
        moneroPendingSet?.fill(0)
        moneroPendingSet = null
    }

    private fun moneroAddressOf(record: KeyRecord): String? {
        val spendKey = record.secretCopy()
        return try {
            MoneroSubaddress.fromSpendKey(spendKey, MoneroNetwork.MAINNET, 0, 0).address
        } catch (_: Throwable) {
            null
        } finally {
            spendKey.fill(0)
        }
    }

    /** 保存 BTC 地址名称与备注；空白名称删除自定义名称。 */
    @Synchronized
    fun renameAddress(
        walletId: String,
        kind: String,
        index: Int,
        label: String,
        note: String
    ) {
        requireUnlocked()
        require(kind == ADDRESS_KIND_RECEIVE || kind == ADDRESS_KIND_CHANGE) { context.getString(R.string.sess_address_kind_invalid) }
        require(index in 0..MAX_ADDRESS_INDEX) { context.getString(R.string.sess_address_index_invalid) }
        require(walletProfiles.any { it.id == walletId }) { context.getString(R.string.sess_wallet_not_found) }
        val normalizedLabel = label.trim()
        val normalizedNote = note.trim()
        require(normalizedLabel.length <= 64) { context.getString(R.string.sess_label_too_long) }
        require(normalizedNote.length <= 200) { context.getString(R.string.sess_note_too_long) }
        val key = addressLabelKey(walletId, kind, index)
        if (normalizedLabel.isEmpty()) {
            addressLabels.remove(key)
        } else {
            addressLabels[key] = normalizedLabel
        }
        if (normalizedNote.isEmpty()) {
            addressNotes.remove(key)
        } else {
            addressNotes[key] = normalizedNote
        }
        save()
    }

    @Synchronized
    fun addressNote(walletId: String, kind: String, index: Int): String =
        addressNotes[addressLabelKey(walletId, kind, index)].orEmpty()

    @Synchronized
    fun addressNoteMap(): Map<String, String> {
        requireUnlocked()
        return addressNotes.toMap()
    }

    @Synchronized
    fun deriveLocalKey(seedId: String, network: BtcNetwork, scriptType: ScriptType): LocalKey {
        requireUnlocked()
        val seed = seedRecords.firstOrNull { it.id == seedId } ?: error(context.getString(R.string.sess_seed_not_found))
        return derive(seed, network, scriptType)
    }

    @Synchronized
    fun createWallet(
        label: String,
        network: BtcNetwork,
        scriptType: ScriptType,
        threshold: Int,
        localSeedId: String,
        otherPublicKeys: List<String>
    ): WalletProfile {
        requireUnlocked()
        val seed = seedRecords.firstOrNull { it.id == localSeedId } ?: error(context.getString(R.string.sess_seed_not_found))
        val others = otherPublicKeys
            .map { it.trim().replace("\n", "").replace("\r", "") }
            .filter { it.isNotEmpty() }
        require(others.size >= 1) { context.getString(R.string.sess_cosigner_min) }
        others.forEach { key ->
            require(FINGERPRINTED_KEY.matches(key)) { context.getString(R.string.sess_cosigner_key_format) }
        }
        val local = derive(seed, network, scriptType)
        val cosigners = listOf(local.publicExpression) + others
        require(cosigners.distinct().size == cosigners.size) { context.getString(R.string.sess_cosigner_duplicate) }
        require(threshold in 1..cosigners.size) {
            context.getString(R.string.sess_threshold_range, cosigners.size)
        }
        require(threshold >= 1) { context.getString(R.string.sess_threshold_invalid) }

        val profile = WalletProfile(
            id = UUID.randomUUID().toString(),
            label = label.trim().ifBlank { context.getString(R.string.sess_default_wallet_name, walletProfiles.size + 1) },
            network = network,
            scriptType = scriptType,
            threshold = threshold,
            cosignerPublicKeys = cosigners,
            localCosignerIndex = 0,
            localSeedId = localSeedId,
            derivationPath = local.derivationPath,
            localFingerprint = local.fingerprint,
            createdAt = System.currentTimeMillis()
        )
        walletProfiles += profile
        save()
        return profile
    }

    @Synchronized
    fun receiveAddress(profile: WalletProfile, index: Int): String =
        BtcMultisigWallet.create(profile.descriptor(), profile.network).use {
            it.receiveAddress(index)
        }

    /** 按需派生单个收款或找零地址，避免一次生成多个未使用地址。 */
    @Synchronized
    fun walletAddress(profile: WalletProfile, kind: String, index: Int): AddressEntry {
        require(kind == ADDRESS_KIND_RECEIVE || kind == ADDRESS_KIND_CHANGE) { context.getString(R.string.sess_address_kind_invalid) }
        require(index in 0..MAX_ADDRESS_INDEX) { context.getString(R.string.sess_address_index_invalid) }
        return BtcMultisigWallet.create(profile.descriptor(), profile.network).use { wallet ->
            val address = if (kind == ADDRESS_KIND_CHANGE) {
                wallet.changeAddress(index)
            } else {
                wallet.receiveAddress(index)
            }
            AddressEntry(index, address)
        }
    }

    @Synchronized
    fun review(profile: WalletProfile, psbtBase64: String): PsbtReview =
        BtcMultisigWallet.create(profile.descriptor(), profile.network).use {
            it.review(psbtBase64)
        }

    /** 用本地种子派生私钥并注入签名；返回更新后的 PSBT。 */
    @Synchronized
    fun sign(profile: WalletProfile, psbtBase64: String, acknowledgeRisks: Boolean): String {
        requireUnlocked()
        val seed = seedRecords.firstOrNull { it.id == profile.localSeedId }
            ?: error(context.getString(R.string.sess_local_seed_missing))
        val material = SeedMaterial.fromWords(seed.wordList(), seed.passphraseText())
        try {
            val public = material.publicExpression(profile.network, profile.derivationPath)
            require(public == profile.localPublicKey) { context.getString(R.string.sess_local_key_mismatch) }
            val secret = material.secretExpression(profile.network, profile.derivationPath)
            val cosigners = profile.cosignerPublicKeys.mapIndexed { index, key ->
                if (index == profile.localCosignerIndex) CosignerKey(key, secret) else CosignerKey(key)
            }
            val descriptor = MultisigDescriptor(profile.threshold, cosigners, profile.scriptType)
            val review = review(profile, psbtBase64)
            val signed = BtcMultisigWallet.create(descriptor, profile.network).use {
                it.sign(psbtBase64, acknowledgeRisks)
            }
            signatureRecords.add(
                0,
                SignatureRecord(
                    id = UUID.randomUUID().toString(),
                    chain = "BTC",
                    walletLabel = profile.label,
                    network = profile.network.name,
                    txid = review.txid,
                    timestamp = System.currentTimeMillis(),
                    inputSat = review.totalInputSat,
                    outputSat = review.totalOutputSat,
                    feeSat = review.feeSat,
                    warningNames = review.warnings.map { it.name },
                    walletId = profile.id,
                    networkKey = "BTC:${profile.network.name}",
                    address = runCatching { receiveAddress(profile, 0) }.getOrDefault(""),
                    txType = "PSBT",
                    targets = review.outputs.filterNot { it.isChange }.mapNotNull { it.address },
                    counterpartyLabel = "",
                    status = "signed"
                )
            )
            while (signatureRecords.size > MAX_RECORDS) {
                signatureRecords.removeAt(signatureRecords.size - 1)
            }
            save()
            return signed
        } finally {
            material.close()
        }
    }

    /** 与签名请求自动匹配的本地账户；[seedIndex] 对应已管理的派生索引。 */
    data class DappAccount(
        val chain: Chain,
        val seedId: String?,
        val keyId: String?,
        val seedIndex: Int,
        val address: String,
        val label: String
    )

    /**
     * 按请求中的签名账户地址自动匹配本地钱包。
     *
     * 仅返回唯一匹配；无匹配或多匹配均抛出异常，调用方不得默认选择其他账户。
     */
    @Synchronized
    fun matchDappAccount(raw: String, request: DappRequest): DappAccount {
        requireUnlocked()
        val payload = DappSignPayload.parse(raw)
        val chain = chainOf(payload)
        val expected = expectedSigner(payload, request)
            ?: throw IllegalArgumentException(context.getString(R.string.sess_cannot_confirm_signer))
        val matches = mutableListOf<DappAccount>()

        keyRecords.filter { it.chain == chain }.forEach { record ->
            val account = importedAccount(record) ?: return@forEach
            if (signerMatches(chain, expected, account.address)) {
                matches += DappAccount(chain, null, record.id, 0, account.address, record.label)
            }
        }

        seedRecords.forEach { seed ->
            val saved = seedAccountMapFor(seed.id, chain)
            val indexes = if (saved.isEmpty()) listOf(0) else saved.map { it.index }
            indexes.distinct().forEach { index ->
                val account = runCatching {
                    ChainAccountDeriver.deriveAtIndex(seed.wordList(), chain, index, seed.passphraseText())
                }.getOrNull() ?: return@forEach
                if (!signerMatches(chain, expected, account.address)) return@forEach
                val savedEntry = saved.firstOrNull { it.index == index }
                val name = savedEntry?.label?.takeIf { it.isNotBlank() } ?: seed.label
                matches += DappAccount(chain, seed.id, null, index, account.address, name)
            }
        }

        require(matches.isNotEmpty()) {
            context.getString(R.string.sess_no_matching_account, expected)
        }
        require(matches.size == 1) {
            context.getString(R.string.sess_multiple_matching_accounts, expected, matches.size)
        }
        return matches.single()
    }

    private fun seedAccountMapFor(seedId: String, chain: Chain): List<SeedAccountEntry> =
        seedAccounts.values.filter { it.seedId == seedId && it.chain == chain }

    private fun chainOf(payload: DappSignPayload): Chain = when (payload) {
        is DappSignPayload.TronTransaction -> Chain.TRON
        is DappSignPayload.TronMessage -> Chain.TRON
        is DappSignPayload.SolanaTransfer -> Chain.SOLANA
        is DappSignPayload.CosmosBankSend -> Chain.COSMOS
        is DappSignPayload.XrpPaymentRequest -> Chain.XRP
        is DappSignPayload.XrpTxRequestPayload -> Chain.XRP
        is DappSignPayload.TonTransferRequest -> Chain.TON
        is DappSignPayload.TonJettonTransferRequest -> Chain.TON
        is DappSignPayload.TonNftTransferRequest -> Chain.TON
        is DappSignPayload.UtxoTransfer -> payload.plan.chain
        else -> Chain.EVM
    }

    private fun expectedSigner(payload: DappSignPayload): String? = when (payload) {
        is DappSignPayload.EvmTransaction -> null
        is DappSignPayload.EvmMessage -> payload.address
        is DappSignPayload.EvmTypedData -> payload.address
        is DappSignPayload.TronTransaction -> null
        is DappSignPayload.TronMessage -> payload.address
        is DappSignPayload.SolanaTransfer -> payload.review.feePayer
        is DappSignPayload.CosmosBankSend -> payload.review.from
        is DappSignPayload.XrpPaymentRequest -> payload.review.account
        is DappSignPayload.XrpTxRequestPayload -> payload.review.account
        is DappSignPayload.TonTransferRequest -> payload.from
        is DappSignPayload.TonJettonTransferRequest -> payload.from
        is DappSignPayload.TonNftTransferRequest -> payload.from
        is DappSignPayload.UtxoTransfer -> payload.plan.inputs.first().address
        else -> null
    }

    /** EVM/TRON 的签名账户在 DappRequest.from 中，单独读取。 */
    private fun expectedSigner(payload: DappSignPayload, request: DappRequest): String? =
        when (payload) {
            is DappSignPayload.EvmTransaction,
            is DappSignPayload.TronTransaction -> request.from
            else -> expectedSigner(payload)
        }

    private fun signerMatches(chain: Chain, expected: String, local: String): Boolean {
        val target = expected.trim()
        return when (chain) {
            Chain.TON -> runCatching {
                TonAddress.parse(target) == TonAddress.parse(local)
            }.getOrDefault(false)
            Chain.TRON -> {
                val text = target.lowercase()
                when {
                    text.startsWith("t") -> text == local.lowercase()
                    text.startsWith("41") && text.length == 42 ->
                        text == tronHexAddress(local)?.lowercase()
                    else -> false
                }
            }
            Chain.EVM -> target.equals(local, ignoreCase = true)
            else -> target == local
        }
    }

    private fun tronHexAddress(address: String): String? = runCatching {
        val payload = Base58.decodeCheck(address)
        if (payload.size == 21 && payload[0] == 0x41.toByte()) hex(payload) else null
    }.getOrNull()

    /**
     * 用种子或导入私钥签署 dApp 请求。
     *
     * 请求必须完整解码；存在风险项时需显式确认。链 ID、nonce、gas 与费用字段由请求提供。
     */
    @Synchronized
    fun signDapp(
        seedId: String?,
        keyId: String?,
        raw: String,
        acknowledgeRisks: Boolean,
        seedIndex: Int = 0
    ): DappSignature {
        requireUnlocked()
        val request = DappDecoder.decode(raw)
        require(request.canSign) { context.getString(R.string.sess_request_not_signable) }
        require(
            request.recognition != DappRecognition.UNKNOWN || acknowledgeRisks
        ) { context.getString(R.string.sess_unknown_tx_requires_confirm) }
        require(!request.requiresAcknowledgment || acknowledgeRisks) { context.getString(R.string.sess_risk_requires_confirm) }
        val payload = DappSignPayload.parse(raw)
        if (payload is DappSignPayload.SolanaTransfer ||
            payload is DappSignPayload.CosmosBankSend ||
            payload is DappSignPayload.XrpPaymentRequest ||
            payload is DappSignPayload.XrpTxRequestPayload ||
            payload is DappSignPayload.TonTransferRequest ||
            payload is DappSignPayload.TonJettonTransferRequest ||
            payload is DappSignPayload.TonNftTransferRequest ||
            payload is DappSignPayload.UtxoTransfer
        ) {
            return signNativeTransfer(payload, seedId, keyId, request, seedIndex)
        }
        val chain = if (payload is DappSignPayload.TronTransaction ||
            payload is DappSignPayload.TronMessage
        ) Chain.TRON else Chain.EVM
        require(chain.supportsSigning) { context.getString(R.string.sess_chain_sign_unsupported, chain.displayName) }

        val key: EvmKey
        val label: String
        val localAddress: String
        if (keyId != null) {
            val record = keyRecords.firstOrNull { it.id == keyId } ?: error(context.getString(R.string.sess_key_not_found))
            require(record.chain == chain) {
                context.getString(R.string.sess_key_chain_mismatch, record.chain.displayName, chain.displayName)
            }
            val probe = ParsedPrivateKey(record.chain, record.secretCopy(), true)
            try {
                localAddress = ChainAccountDeriver.fromPrivateKey(probe).address
            } finally {
                probe.close()
            }
            key = EvmKey.fromPrivateKey(record.secretCopy())
            label = record.label
        } else {
            val id = seedId ?: error(context.getString(R.string.sess_select_seed))
            val seed = seedRecords.firstOrNull { it.id == id } ?: error(context.getString(R.string.sess_seed_not_found))
            localAddress = ChainAccountDeriver.deriveAtIndex(seed.wordList(), chain, seedIndex, seed.passphraseText()).address
            val secret = ChainAccountDeriver.derivePrivateKeyAtIndex(
                seed.wordList(),
                chain,
                seedIndex,
                seed.passphraseText()
            )
            key = try {
                EvmKey.fromPrivateKey(secret)
            } finally {
                secret.fill(0)
            }
            label = seed.label
        }
        try {
            val evmAddress = key.address()
            val expected = when (payload) {
                is DappSignPayload.EvmTransaction -> request.from
                is DappSignPayload.EvmMessage -> payload.address
                is DappSignPayload.EvmTypedData -> payload.address
                is DappSignPayload.TronTransaction -> request.from
                is DappSignPayload.TronMessage -> payload.address
                else -> null
            }
            if (!expected.isNullOrBlank()) {
                if (payload is DappSignPayload.TronTransaction ||
                    payload is DappSignPayload.TronMessage
                ) {
                    val text = expected.trim()
                    val hexAddress = "41" + evmAddress.removePrefix("0x").lowercase()
                    val matched = when {
                        text.startsWith("T", ignoreCase = true) -> text.equals(localAddress, true)
                        text.startsWith("41", ignoreCase = true) && text.length == 42 ->
                            text.equals(hexAddress, true)
                        else -> false
                    }
                    require(matched) {
                        context.getString(R.string.sess_address_mismatch, localAddress, expected)
                    }
                } else {
                    require(expected.equals(evmAddress, ignoreCase = true)) {
                        context.getString(R.string.sess_address_mismatch, evmAddress, expected)
                    }
                }
            }
            val signature = when (payload) {
                is DappSignPayload.EvmTransaction -> {
                    val chainId = BigInteger.valueOf(payload.chainId)
                    val maxFee = payload.maxFeePerGas
                    if (maxFee != null) {
                        key.signEip1559Transaction(
                            chainId = chainId,
                            nonce = payload.nonce,
                            maxPriorityFeePerGas = payload.maxPriorityFeePerGas ?: maxFee,
                            maxFeePerGas = maxFee,
                            gasLimit = payload.gasLimit,
                            to = payload.to,
                            value = payload.value,
                            data = payload.data
                        )
                    } else {
                        key.signLegacyTransaction(
                            nonce = payload.nonce,
                            gasPrice = payload.gasPrice ?: error(context.getString(R.string.sess_missing_gasprice)),
                            gasLimit = payload.gasLimit,
                            to = payload.to,
                            value = payload.value,
                            data = payload.data,
                            chainId = chainId
                        )
                    }
                }
                is DappSignPayload.EvmMessage -> "0x" + hex(key.personalSign(payload.message))
                is DappSignPayload.EvmTypedData ->
                    "0x" + hex(key.signDigest(key.eip712Digest(payload.json)))
                is DappSignPayload.TronTransaction -> {
                    // 权限变更后若本机地址不在新 owner 权限中，账户将失去控制，直接拒绝。
                    val review = TronRawTransaction.permissionReview(payload.rawData)
                    if (review != null) {
                        val signer = "41" + evmAddress.removePrefix("0x").lowercase()
                        require(review.ownerKeys.any { it.address.equals(signer, ignoreCase = true) }) {
                            context.getString(R.string.sess_tron_permission_owner_must_include_signer)
                        }
                    }
                    val digest = MessageDigest.getInstance("SHA-256").digest(payload.rawData)
                    val txId = payload.txId?.removePrefix("0x")?.lowercase()
                    if (txId != null) {
                        require(txId == hex(digest)) { context.getString(R.string.sess_tron_txid_mismatch) }
                    }
                    "0x" + hex(key.signDigest(digest))
                }
                is DappSignPayload.TronMessage -> "0x" + hex(key.tronMessageSign(payload.message))
                else -> error(context.getString(R.string.sess_unexpected_payload))
            }
            val recordId = when (payload) {
                is DappSignPayload.EvmTransaction ->
                    "0x" + hex(Keccak.keccak256(hexToBytes(signature)))
                is DappSignPayload.TronTransaction ->
                    payload.txId ?: ("0x" + hex(MessageDigest.getInstance("SHA-256")
                        .digest(payload.rawData)))
                else -> localAddress
            }
            appendSignatureRecord(chain, label, request, recordId, keyId ?: seedId.orEmpty())
            return DappSignature(
                address = localAddress,
                chain = request.chainName,
                method = request.rawMethod,
                signature = signature
            )
        } finally {
            key.close()
        }
    }

    /** 签署 Solana、Cosmos、XRP、TON 原生转账；密钥使用后立即清零。 */
    private fun signNativeTransfer(
        payload: DappSignPayload,
        seedId: String?,
        keyId: String?,
        request: DappRequest,
        seedIndex: Int
    ): DappSignature {
        val chain = when (payload) {
            is DappSignPayload.SolanaTransfer -> Chain.SOLANA
            is DappSignPayload.CosmosBankSend -> Chain.COSMOS
            is DappSignPayload.XrpPaymentRequest -> Chain.XRP
        is DappSignPayload.XrpTxRequestPayload -> Chain.XRP
            is DappSignPayload.TonTransferRequest -> Chain.TON
            is DappSignPayload.TonJettonTransferRequest -> Chain.TON
            is DappSignPayload.TonNftTransferRequest -> Chain.TON
            is DappSignPayload.UtxoTransfer -> payload.plan.chain
            else -> error(context.getString(R.string.sess_unexpected_native_payload))
        }
        require(chain.supportsSigning) { context.getString(R.string.sess_chain_sign_unsupported, chain.displayName) }
        var secret: ByteArray? = null
        try {
            val label: String
            var localAddress: String
            if (keyId != null) {
                val record = keyRecords.firstOrNull { it.id == keyId } ?: error(context.getString(R.string.sess_key_not_found))
                require(record.chain == chain) {
                    context.getString(R.string.sess_key_chain_mismatch, record.chain.displayName, chain.displayName)
                }
                secret = record.secretCopy()
                val probe = ParsedPrivateKey(record.chain, secret.copyOf(), true)
                try {
                    localAddress = ChainAccountDeriver.fromPrivateKey(probe).address
                } finally {
                    probe.close()
                }
                label = record.label
            } else {
                val id = seedId ?: error(context.getString(R.string.sess_select_seed))
                val seed = seedRecords.firstOrNull { it.id == id } ?: error(context.getString(R.string.sess_seed_not_found))
                secret = ChainAccountDeriver.derivePrivateKeyAtIndex(
                    seed.wordList(),
                    chain,
                    seedIndex,
                    seed.passphraseText()
                )
                localAddress = ChainAccountDeriver.deriveAtIndex(
                    seed.wordList(),
                    chain,
                    seedIndex,
                    seed.passphraseText()
                ).address
                label = seed.label
            }
            val key = requireNotNull(secret)
            val signature: String
            val recordId: String
            when (payload) {
                is DappSignPayload.SolanaTransfer -> {
                    require(payload.review.feePayer == localAddress) {
                        context.getString(R.string.sess_address_mismatch, localAddress, payload.review.feePayer)
                    }
                    signature = SolanaTransaction.sign(payload.message, key)
                    recordId = SolanaTransaction.transactionSignature(signature)
                }
                is DappSignPayload.CosmosBankSend -> {
                    require(payload.review.from == localAddress) {
                        context.getString(R.string.sess_address_mismatch, localAddress, payload.review.from)
                    }
                    signature = CosmosTransaction.sign(
                        payload.body,
                        payload.authInfo,
                        payload.chainId,
                        payload.accountNumber,
                        key
                    )
                    recordId = CosmosTransaction.transactionHash(signature)
                }
                is DappSignPayload.XrpPaymentRequest -> {
                    require(payload.review.account == localAddress) {
                        context.getString(R.string.sess_address_mismatch, localAddress, payload.review.account)
                    }
                    signature = XrpTransaction.sign(
                        payload.payment,
                        key,
                        Secp256k1.compressedPublicKey(key)
                    )
                    recordId = XrpTransaction.txHash(signature)
                }
                is DappSignPayload.XrpTxRequestPayload -> {
                    require(payload.review.account == localAddress) {
                        context.getString(R.string.sess_address_mismatch, localAddress, payload.review.account)
                    }
                    signature = XrpTransaction.sign(
                        payload.request,
                        key,
                        Secp256k1.compressedPublicKey(key)
                    )
                    recordId = XrpTransaction.txHash(signature)
                }
                is DappSignPayload.TonTransferRequest -> {
                    val publicKey = Ed25519Key.fromSeed(key).use { it.publicKey() }
                    val own = TonWalletV4R2.address(publicKey)
                    localAddress = own.format(bounceable = false)
                    require(TonAddress.parse(payload.from) == own) {
                        context.getString(R.string.sess_address_mismatch, localAddress, payload.from)
                    }
                    val signed = TonWalletV4R2.signTransfer(publicKey, key, payload.transfer)
                    signature = signed.signedBocBase64
                    recordId = signed.bodyHash
                }
                is DappSignPayload.TonJettonTransferRequest -> {
                    val publicKey = Ed25519Key.fromSeed(key).use { it.publicKey() }
                    val own = TonWalletV4R2.address(publicKey)
                    localAddress = own.format(bounceable = false)
                    require(TonAddress.parse(payload.from) == own) {
                        context.getString(R.string.sess_address_mismatch, localAddress, payload.from)
                    }
                    val signed = TonWalletV4R2.signJettonTransfer(publicKey, key, payload.jetton)
                    signature = signed.signedBocBase64
                    recordId = signed.bodyHash
                }
                is DappSignPayload.TonNftTransferRequest -> {
                    val publicKey = Ed25519Key.fromSeed(key).use { it.publicKey() }
                    val own = TonWalletV4R2.address(publicKey)
                    localAddress = own.format(bounceable = false)
                    require(TonAddress.parse(payload.from) == own) {
                        context.getString(R.string.sess_address_mismatch, localAddress, payload.from)
                    }
                    val signed = TonWalletV4R2.signNftTransfer(publicKey, key, payload.nft)
                    signature = signed.signedBocBase64
                    recordId = signed.bodyHash
                }
                is DappSignPayload.UtxoTransfer -> {
                    val plan = payload.plan
                    require(plan.inputs.all { it.address == localAddress }) {
                        context.getString(
                            R.string.sess_address_mismatch,
                            localAddress,
                            plan.inputs.firstOrNull()?.address.orEmpty()
                        )
                    }
                    val signed = UtxoTransaction.sign(
                        plan,
                        key,
                        Secp256k1.compressedPublicKey(key)
                    )
                    signature = signed.rawTx
                    recordId = signed.txid
                }
                else -> error(context.getString(R.string.sess_unexpected_native_payload))
            }
            appendSignatureRecord(chain, label, request, recordId, keyId ?: seedId.orEmpty())
            return DappSignature(
                address = localAddress,
                chain = request.chainName,
                method = request.rawMethod,
                signature = signature
            )
        } finally {
            secret?.fill(0)
        }
    }

    private fun appendSignatureRecord(
        chain: Chain,
        label: String,
        request: DappRequest,
        txid: String,
        walletId: String
    ) {
        val networkKey = if (chain == Chain.EVM && !request.chainId.isNullOrBlank()) {
            "EVM:${request.chainId}"
        } else {
            chain.id
        }
        signatureRecords.add(
            0,
            SignatureRecord(
                id = UUID.randomUUID().toString(),
                chain = chain.id,
                walletLabel = label,
                network = request.chainName,
                txid = txid,
                timestamp = System.currentTimeMillis(),
                inputSat = null,
                outputSat = 0,
                feeSat = null,
                warningNames = request.risks.map { it.name },
                walletId = walletId,
                networkKey = networkKey,
                address = request.from.orEmpty(),
                txType = request.rawMethod.ifBlank { request.method.name },
                targets = listOfNotNull(request.to?.takeIf { it.isNotBlank() }),
                counterpartyLabel = request.origin.orEmpty(),
                status = "signed"
            )
        )
        while (signatureRecords.size > MAX_RECORDS) {
            signatureRecords.removeAt(signatureRecords.size - 1)
        }
        save()
    }

    @Synchronized
    fun wipe(grant: AuthGrant) {
        grant.consume(SensitiveAction.WIPE_VAULT)
        clearState()
        VaultStore.delete(context)
        runCatching { VaultCrypto.deleteKeystoreKey() }
    }

    override fun close() = lock()

    private fun importedAccount(record: KeyRecord): ChainAccount? = runCatching {
        val parsed = ParsedPrivateKey(record.chain, record.secretCopy(), true)
        try {
            ChainAccountDeriver.fromPrivateKey(parsed)
        } finally {
            parsed.close()
        }
    }.getOrNull()

    private fun derive(seed: SeedRecord, network: BtcNetwork, scriptType: ScriptType): LocalKey {
        val path = BtcDerivation.accountPath(network, scriptType)
        SeedMaterial.fromWords(seed.wordList(), seed.passphraseText()).use { material ->
            return LocalKey(
                seedId = seed.id,
                publicExpression = material.publicExpression(network, path),
                fingerprint = material.fingerprint(network),
                derivationPath = path
            )
        }
    }

    private fun save() {
        val currentDek = dek ?: error(context.getString(R.string.sess_vault_locked))
        val base = envelope ?: error(context.getString(R.string.sess_vault_state_invalid))
        val plain = VaultPayloadCodec.encode(
            seedRecords, walletProfiles, signatureRecords, authPolicy, addressLabels,
            keyRecords, seedAccounts, addressNotes, btcAddressCounts, seedAccountNext,
            seedHiddenNetworks.mapValues { it.value.toSet() },
            singleSigProfiles
        )
        val blob = try {
            VaultCrypto.aesGcmEncrypt(currentDek, plain)
        } finally {
            plain.fill(0)
        }
        val updated = base.copy(payload = blob)
        VaultStore.write(context, updated)
        envelope = updated
    }

    private fun load(stored: VaultEnvelope, unwrappedDek: ByteArray): Boolean {
        val plain = try {
            VaultCrypto.aesGcmDecrypt(unwrappedDek, stored.payload)
        } catch (error: Exception) {
            unwrappedDek.fill(0)
            return false
        }
        val decoded = try {
            VaultPayloadCodec.decode(plain)
        } catch (error: Exception) {
            plain.fill(0)
            unwrappedDek.fill(0)
            return false
        }
        plain.fill(0)
        clearState()
        seedRecords.addAll(decoded.seeds)
        walletProfiles.addAll(decoded.wallets)
        keyRecords.addAll(decoded.keys)
        signatureRecords.addAll(decoded.records)
        addressLabels.putAll(decoded.addressLabels)
        addressNotes.putAll(decoded.addressNotes)
        btcAddressCounts.putAll(decoded.btcAddressCounts)
        seedAccountNext.putAll(decoded.seedAccountNext)
        seedAccounts.putAll(decoded.seedAccounts)
        seedHiddenNetworks.putAll(
            decoded.seedHiddenNetworks.mapValues { it.value.toMutableSet() }
        )
        singleSigProfiles.addAll(decoded.singleSigProfiles)
        authPolicy = decoded.authPolicy
        dek = unwrappedDek
        envelope = stored
        return true
    }

    private fun readEnvelope(): VaultEnvelope? =
        runCatching { VaultStore.read(context) }.getOrNull()

    private fun clearState() {
        cancelMoneroSign()
        seedRecords.forEach { it.zeroize() }
        seedRecords.clear()
        keyRecords.forEach { it.zeroize() }
        keyRecords.clear()
        chainAccountCache.clear()
        walletProfiles.clear()
        singleSigProfiles.clear()
        signatureRecords.clear()
        addressLabels.clear()
        addressNotes.clear()
        btcAddressCounts.clear()
        seedAccountNext.clear()
        seedAccounts.clear()
        seedHiddenNetworks.clear()
        authPolicy = AuthPolicy()
        dek?.fill(0)
        dek = null
        envelope = null
    }

    private fun derivePasswordKey(
        password: CharArray,
        salt: ByteArray,
        params: VaultCrypto.Argon2Params
    ): ByteArray {
        val bytes = passwordBytes(password)
        return try {
            VaultCrypto.derivePasswordKey(bytes, salt, params)
        } finally {
            bytes.fill(0)
        }
    }

    private fun passphraseBytes(passphrase: CharArray): ByteArray = passwordBytes(passphrase)

    private fun passwordBytes(password: CharArray): ByteArray {
        val buffer = Charsets.UTF_8.encode(CharBuffer.wrap(password))
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        if (buffer.hasArray()) buffer.array().fill(0)
        return bytes
    }

    private fun requireUnlocked() {
        check(dek != null) { context.getString(R.string.sess_vault_locked) }
    }

    private fun hex(bytes: ByteArray): String {
        val table = "0123456789abcdef"
        return buildString(bytes.size * 2) {
            bytes.forEach { byte ->
                val value = byte.toInt() and 0xff
                append(table[value ushr 4])
                append(table[value and 0x0f])
            }
        }
    }

    private fun hexToBytes(value: String): ByteArray {
        val text = value.removePrefix("0x").removePrefix("0X")
        require(text.length % 2 == 0) { context.getString(R.string.sess_hex_length_invalid) }
        return ByteArray(text.length / 2) { index ->
            text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 8
        const val MAX_RECORDS = 200
        const val MAX_ADDRESS_INDEX = 1000
        val FINGERPRINTED_KEY = Regex("""^\[[0-9a-fA-F]{8}/[^\]]*\].+$""")
    }
}
