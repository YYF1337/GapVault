package org.gapvault.cold

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.gapvault.cold.R
import org.gapvault.cold.auth.AuthGrant
import org.gapvault.cold.auth.BiometricProof
import org.gapvault.cold.auth.PasswordProof
import org.gapvault.cold.vault.AuthPolicy
import org.gapvault.cold.vault.BackupType
import org.gapvault.cold.vault.SeedAccountEntry
import org.gapvault.cold.vault.SeedRecord
import org.gapvault.cold.vault.SignatureRecord
import org.gapvault.cold.vault.VaultSession
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.PsbtReview
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.core.chain.ImportedAccount
import org.gapvault.core.dapp.DappDecoder
import org.gapvault.core.dapp.DappEnvelope
import org.gapvault.core.dapp.DappRequest
import org.gapvault.core.dapp.DappSignature
import org.gapvault.core.evm.EvmKey
import org.gapvault.core.monero.MoneroQr
import org.gapvault.core.monero.MoneroSignedResult
import org.gapvault.core.monero.MoneroUnsignedReview
import org.gapvault.core.vault.WalletMatcher
import org.gapvault.core.vault.BtcSingleSigProfile
import org.gapvault.core.vault.WalletProfile
import org.gapvault.core.watch.ExportedSingleSig
import org.gapvault.core.watch.ExportedWallet
import org.gapvault.core.watch.WatchExport

/**
 * 冷端界面状态。
 *
 * 重活（Argon2id、文件读写、BDK 签名）全部在后台线程执行，
 * 解锁状态、种子与交易核对结果集中在此暴露给 Compose。
 */
class ColdViewModel(application: Application) : AndroidViewModel(application) {

    private val session = VaultSession(application)

    var hasVault by mutableStateOf(session.hasVault)
        private set
    var unlocked by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var authInProgress by mutableStateOf(false)
        private set

    var seeds by mutableStateOf<List<SeedRecord>>(emptyList())
        private set
    var wallets by mutableStateOf<List<WalletProfile>>(emptyList())
        private set
    var singleSigWallets by mutableStateOf<List<BtcSingleSigProfile>>(emptyList())
        private set
    var importedKeys by mutableStateOf<List<ImportedAccount>>(emptyList())
        private set
    var records by mutableStateOf<List<SignatureRecord>>(emptyList())
        private set
    var addressLabels by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var addressNotes by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var seedAccountMap by mutableStateOf<Map<String, List<SeedAccountEntry>>>(emptyMap())
        private set
    var seedHiddenNetworks by mutableStateOf<Map<String, Set<String>>>(emptyMap())
        private set
    var authPolicy by mutableStateOf(AuthPolicy())
        private set

    var pendingPsbt by mutableStateOf<String?>(null)
        private set
    var matches by mutableStateOf<List<WalletProfile>>(emptyList())
        private set
    var selectedWallet by mutableStateOf<WalletProfile?>(null)
        private set
    var singleSigMatches by mutableStateOf<List<BtcSingleSigProfile>>(emptyList())
        private set
    var selectedSingleSig by mutableStateOf<BtcSingleSigProfile?>(null)
        private set
    var singleSigReview by mutableStateOf<PsbtReview?>(null)
        private set
    var review by mutableStateOf<PsbtReview?>(null)
        private set
    var reviewError by mutableStateOf<String?>(null)
        private set
    var signedPsbt by mutableStateOf<String?>(null)
        private set
    var signing by mutableStateOf(false)
        private set

    var dappRaw by mutableStateOf<String?>(null)
        private set
    var dappRequest by mutableStateOf<DappRequest?>(null)
        private set
    var dappSigned by mutableStateOf<DappSignature?>(null)
        private set
    var dappSigning by mutableStateOf(false)
        private set
    var dappSeedId by mutableStateOf<String?>(null)
        private set
    var dappKeyId by mutableStateOf<String?>(null)
        private set
    var dappSeedIndex by mutableStateOf(0)
        private set
    var dappAccount by mutableStateOf<VaultSession.DappAccount?>(null)
        private set
    var dappError by mutableStateOf<String?>(null)
        private set

    var moneroAddress by mutableStateOf<String?>(null)
        private set
    var moneroReview by mutableStateOf<MoneroUnsignedReview?>(null)
        private set
    var moneroSigned by mutableStateOf<MoneroSignedResult?>(null)
        private set
    var moneroSigning by mutableStateOf(false)
        private set
    var moneroError by mutableStateOf<String?>(null)
        private set
    private var moneroPendingText by mutableStateOf<String?>(null)
    private var dappDigest: String? = null

    fun clearMessage() {
        message = null
    }

    fun showMessage(text: String) {
        message = text
    }

    fun beginAuth() {
        authInProgress = true
    }

    fun endAuth() {
        authInProgress = false
    }

    // ---- 保险库生命周期 ----

    fun createVault(password: CharArray, onResult: (Boolean) -> Unit) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.create(password) }
            }
            password.fill('\u0000')
            busy = false
            hasVault = session.hasVault
            unlocked = session.isUnlocked
            result.onSuccess { refresh() }
                .onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_vault_create_failed) }
            onResult(result.isSuccess)
        }
    }

    fun unlockWithPassword(password: CharArray, onResult: (Boolean) -> Unit) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.Default) { session.unlockWithPassword(password) }
            }.getOrElse {
                message = it.message ?: getApplication<Application>().getString(R.string.core_unlock_failed)
                false
            }
            password.fill('\u0000')
            busy = false
            unlocked = session.isUnlocked
            if (ok) {
                refresh()
            } else if (message == null) {
                message = getApplication<Application>().getString(R.string.core_unlock_password_wrong)
            }
            onResult(ok)
        }
    }

    fun unlockWithKeystore(proof: BiometricProof, onResult: (Boolean) -> Unit) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.Default) { session.unlockWithKeystore(proof) }
            }.getOrElse {
                message = it.message ?: getApplication<Application>().getString(R.string.core_unlock_failed)
                false
            }
            busy = false
            unlocked = session.isUnlocked
            if (ok) {
                refresh()
            } else if (message == null) {
                message = getApplication<Application>().getString(R.string.core_unlock_keystore_failed)
            }
            onResult(ok)
        }
    }

    fun verifyPassword(password: CharArray, onResult: (PasswordProof?) -> Unit) {
        viewModelScope.launch {
            val proof = runCatching {
                withContext(Dispatchers.Default) { session.verifyPassword(password) }
            }.getOrNull()
            password.fill('\u0000')
            onResult(proof)
        }
    }

    fun lock() {
        session.lock()
        unlocked = false
        seeds = emptyList()
        wallets = emptyList()
        singleSigWallets = emptyList()
        importedKeys = emptyList()
        records = emptyList()
        addressLabels = emptyMap()
        addressNotes = emptyMap()
        seedAccountMap = emptyMap()
        seedHiddenNetworks = emptyMap()
        authPolicy = AuthPolicy()
        resetTransaction()
        resetDapp()
        message = null
        authInProgress = false
    }

    /** 更新签名验证方式；调用方须先复核自定义密码。 */
    fun updateAuthPolicy(requireBiometric: Boolean, requirePassword: Boolean, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.Default) {
                    session.updateAuthPolicy(AuthPolicy(requireBiometric, requirePassword))
                }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_auth_policy_update_failed) }.isSuccess
            if (ok) {
                authPolicy = session.authPolicy()
                message = getApplication<Application>().getString(R.string.core_auth_policy_updated)
            }
            onResult(ok)
        }
    }

    /** 应用进入后台时锁定，认证进行中除外。 */
    fun lockIfIdle() {
        if (unlocked && !authInProgress) lock()
    }

    fun wipeVault(grant: AuthGrant) {
        session.wipe(grant)
        hasVault = false
        lock()
        message = getApplication<Application>().getString(R.string.core_vault_wiped)
    }

    // ---- 种子与钱包 ----

    fun generateSeed(
        label: String,
        wordCount: Int,
        backupType: BackupType,
        shamirThreshold: Int,
        shamirTotal: Int,
        passphrase: CharArray = CharArray(0),
        entropyOverride: ByteArray? = null,
        onResult: (SeedRecord?) -> Unit
    ) {
        viewModelScope.launch {
            val record = runCatching {
                withContext(Dispatchers.Default) {
                    session.createSeed(label, wordCount, backupType, shamirThreshold, shamirTotal, passphrase, entropyOverride)
                }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_seed_generate_failed) }.getOrNull()
            passphrase.fill('\u0000')
            entropyOverride?.fill(0)
            refresh()
            onResult(record)
        }
    }

    fun importSeed(label: String, text: String, passphrase: CharArray = CharArray(0), onResult: (SeedRecord?) -> Unit) {
        viewModelScope.launch {
            val record = runCatching {
                withContext(Dispatchers.Default) { session.importSeed(label, text, passphrase) }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_seed_import_failed) }.getOrNull()
            passphrase.fill('\u0000')
            refresh()
            onResult(record)
        }
    }

    fun importShamirSeed(
        label: String,
        text: String,
        passphrase: CharArray = CharArray(0),
        bip39Passphrase: CharArray = CharArray(0),
        totalShares: Int? = null,
        onResult: (SeedRecord?) -> Unit
    ) {
        viewModelScope.launch {
            val record = runCatching {
                withContext(Dispatchers.Default) {
                    session.importShamirSeed(label, text, passphrase, bip39Passphrase, totalShares)
                }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_seed_shamir_import_failed) }.getOrNull()
            passphrase.fill('\u0000')
            bip39Passphrase.fill('\u0000')
            refresh()
            onResult(record)
        }
    }

    fun deleteSeed(id: String, grant: AuthGrant, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.deleteSeed(id, grant) }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_seed_delete_failed) }
            refresh()
            onResult(result.isSuccess)
        }
    }

    fun deleteWallet(id: String, grant: AuthGrant, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.deleteWallet(id, grant) }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_wallet_delete_failed) }
            refresh()
            onResult(result.isSuccess)
        }
    }

    fun createSingleSigWallet(
        label: String,
        seedId: String,
        addressType: BtcAddressType,
        onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.Default) {
                    session.createSingleSigWallet(label, seedId, addressType)
                }
            }.onFailure {
                message = it.message ?: getApplication<Application>()
                    .getString(R.string.core_wallet_create_failed)
            }.isSuccess
            refresh()
            if (ok) message = getApplication<Application>().getString(R.string.core_wallet_created)
            onResult(ok)
        }
    }

    fun deleteSingleSigWallet(id: String, grant: AuthGrant, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.deleteSingleSigWallet(id, grant) }
            }.onFailure {
                message = it.message ?: getApplication<Application>()
                    .getString(R.string.core_wallet_delete_failed)
            }
            refresh()
            onResult(result.isSuccess)
        }
    }

    fun renameSingleSigWallet(id: String, label: String, note: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) { session.renameSingleSigWallet(id, label, note) }
            }.onFailure {
                message = it.message ?: getApplication<Application>()
                    .getString(R.string.core_wallet_info_save_failed)
            }
            refresh()
        }
    }

    fun singleSigReceiveAddress(profile: BtcSingleSigProfile, index: Int): String? =
        runCatching { session.singleSigReceiveAddress(profile, index) }.getOrNull()

    fun singleSigAddressCount(id: String): Int =
        runCatching { session.singleSigAddressCount(id) }.getOrDefault(1)

    fun addSingleSigAddress(id: String) {
        viewModelScope.launch {
            val index = runCatching {
                withContext(Dispatchers.Default) { session.addSingleSigAddress(id) }
            }.onFailure {
                message = it.message ?: getApplication<Application>()
                    .getString(R.string.core_address_add_failed)
            }.getOrNull() ?: return@launch
            message = getApplication<Application>().getString(R.string.core_btc_address_added, index)
            refresh()
        }
    }

    fun singleSigNote(id: String): String =
        runCatching { session.singleSigNote(id) }.getOrDefault("")

    fun renameSingleSigAddress(profileId: String, index: Int, label: String, note: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    session.renameSingleSigAddress(profileId, index, label, note)
                }
            }.onFailure {
                message = it.message ?: getApplication<Application>()
                    .getString(R.string.core_address_label_save_failed)
            }
            refresh()
        }
    }

    fun singleSigCreatedAt(id: String): Long =
        runCatching { session.singleSigCreatedAt(id) }.getOrDefault(0L)

    fun createWallet(
        label: String,
        network: BtcNetwork,
        scriptType: ScriptType,
        threshold: Int,
        localSeedId: String,
        otherKeys: List<String>,
        onResult: (Boolean) -> Unit
    ) {        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.Default) {
                    session.createWallet(label, network, scriptType, threshold, localSeedId, otherKeys)
                }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_wallet_create_failed) }.isSuccess
            refresh()
            if (ok) message = getApplication<Application>().getString(R.string.core_wallet_created)
            onResult(ok)
        }
    }

    fun localKey(seedId: String, network: BtcNetwork, scriptType: ScriptType): VaultSession.LocalKey? =
        runCatching { session.deriveLocalKey(seedId, network, scriptType) }.getOrNull()

    /** 按助记词派生全部可派生链账户。 */
    fun chainAccounts(seedId: String): List<ChainAccount> =
        runCatching { session.chainAccounts(seedId) }.getOrDefault(emptyList())

    /** 某种子某链已保存的派生地址。 */
    fun seedAccountsFor(seedId: String, chain: Chain): List<SeedAccountEntry> =
        seedAccountMap[seedId].orEmpty().filter { it.chain == chain }.sortedBy { it.index }

    fun hiddenNetworks(seedId: String): Set<String> =
        seedHiddenNetworks[seedId].orEmpty()

    fun updateHiddenNetworks(seedId: String, keys: Set<String>) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) { session.updateHiddenNetworks(seedId, keys) }
            }.onFailure {
                message = it.message
                    ?: getApplication<Application>().getString(R.string.core_label_save_failed)
            }
            refresh()
        }
    }

    /** 详情页即时派生：展示某索引地址但不落盘。 */
    fun deriveSeedAccount(seedId: String, chain: Chain, index: Int): ChainAccount? =
        runCatching { session.deriveSeedAccount(seedId, chain, index) }.getOrNull()

    /** 派生下一地址并保存。 */
    fun addSeedAccount(seedId: String, chain: Chain, onResult: (SeedAccountEntry?) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.addSeedAccount(seedId, chain) }
            }
            busy = false
            result.onSuccess {
                // 派生成功不再弹 Notice：列表里直接出现新地址即是反馈。
                refresh()
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_address_derive_failed) }
            onResult(result.getOrNull())
        }
    }

    /** 仅修改名称时保留已有备注。 */
    fun renameSeedAccount(seedId: String, chain: Chain, index: Int, label: String) {
        val note = seedAccountMap[seedId]
            ?.firstOrNull { it.chain == chain && it.index == index }
            ?.note.orEmpty()
        renameSeedAccount(seedId, chain, index, label, note)
    }

    fun renameSeedAccount(
        seedId: String,
        chain: Chain,
        index: Int,
        label: String,
        note: String
    ) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    session.renameSeedAccount(seedId, chain, index, label, note)
                }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_label_save_failed) }
            refresh()
        }
    }

    /** 修改助记词钱包名称与备注。 */
    fun renameSeed(id: String, label: String, note: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) { session.renameSeed(id, label, note) }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_wallet_info_save_failed) }
            refresh()
        }
    }

    /** 修改 BTC 多签钱包名称与备注。 */
    fun renameWalletProfile(id: String, label: String, note: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) { session.renameWallet(id, label, note) }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_wallet_info_save_failed) }
            refresh()
        }
    }

    fun btcAddressCount(walletId: String): Int =
        runCatching { session.btcAddressCount(walletId) }.getOrDefault(1)

    fun addressNote(walletId: String, kind: String, index: Int): String =
        addressNotes[org.gapvault.cold.vault.addressLabelKey(walletId, kind, index)].orEmpty()

    /** 记录下一个 BTC 收款地址。 */
    fun addBtcAddress(walletId: String) {
        viewModelScope.launch {
            val index = runCatching {
                withContext(Dispatchers.Default) { session.addBtcAddress(walletId) }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_address_add_failed) }.getOrNull() ?: return@launch
            message = getApplication<Application>().getString(R.string.core_btc_address_added, index)
            refresh()
        }
    }

    /** 导出导入私钥的十六进制备份；仅在敏感确认后调用。 */
    fun privateKeyBackup(id: String, grant: AuthGrant): String? =
        runCatching { session.privateKeyBackup(id, grant) }.onFailure {
            message = it.message ?: getApplication<Application>().getString(R.string.core_private_key_export_failed)
        }.getOrNull()

    fun removeSeedAccount(seedId: String, chain: Chain, index: Int, grant: AuthGrant) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    session.removeSeedAccount(seedId, chain, index, grant)
                }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_address_delete_failed) }
            refresh()
        }
    }

    /** 仅修改名称时保留已有备注。 */
    fun renamePrivateKey(id: String, label: String, onResult: (Boolean) -> Unit) {
        renamePrivateKey(id, label, session.keyNote(id), onResult)
    }

    /** 重命名导入私钥钱包与备注。 */
    fun renamePrivateKey(
        id: String,
        label: String,
        note: String,
        onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.Default) { session.renamePrivateKey(id, label, note) }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_rename_failed) }.isSuccess
            refresh()
            onResult(ok)
        }
    }

    /** 助记词备份词；仅在双因素授权后调用。 */
    fun seedBackupWords(id: String, grant: AuthGrant): List<String>? =
        runCatching { session.seedBackupWords(id, grant) }.onFailure {
            message = it.message ?: getApplication<Application>().getString(R.string.core_seed_export_failed)
        }.getOrNull()

    /** SLIP-39 分片内容；仅在双因素授权后调用。 */
    fun seedPassphrase(id: String, grant: AuthGrant): String? =
        runCatching { session.seedPassphrase(id, grant) }.onFailure {
            message = it.message
        }.getOrDefault("")

    fun shamirBackupShares(id: String, grant: AuthGrant): List<String>? =
        runCatching { session.shamirBackupShares(id, grant) }.onFailure {
            message = it.message ?: getApplication<Application>().getString(R.string.core_seed_export_failed)
        }.getOrNull()

    /** Monero 私钥的官方 25 词备份；仅在敏感确认后由界面调用。 */
    fun moneroBackupWords(id: String, grant: AuthGrant): List<String>? =
        runCatching { session.moneroBackupWords(id, grant) }.getOrNull()

    /** Monero view 私钥（hex）；仅在敏感确认后由界面调用，用于创建 view-only 钱包。 */
    fun moneroViewKey(id: String, grant: AuthGrant): String? =
        runCatching { session.moneroViewKeyHex(id, grant) }.getOrNull()

    /** Monero 收款子地址；账户/索引 0/0 返回主地址。 */
    fun moneroSubaddress(id: String, major: Int, minor: Int): String? =
        runCatching { session.moneroSubaddress(id, major, minor) }.getOrNull()

    fun keyNote(id: String): String = runCatching { session.keyNote(id) }.getOrDefault("")

    fun keyCreatedAt(id: String): Long =
        runCatching { session.keyCreatedAt(id) }.getOrDefault(0L)

    private fun privateKeyErrorMessage(error: Throwable): String {
        val app = getApplication<Application>()
        val keyError = (error as? org.gapvault.core.chain.PrivateKeyParseException)?.error
            ?: return error.message ?: app.getString(R.string.core_private_key_import_failed)
        val res = when (keyError) {
            org.gapvault.core.chain.PrivateKeyError.NOT_IMPORTABLE -> R.string.pkey_err_not_importable
            org.gapvault.core.chain.PrivateKeyError.EMPTY -> R.string.pkey_err_empty
            org.gapvault.core.chain.PrivateKeyError.XMR_HEX_OR_25_WORDS -> R.string.pkey_err_xmr_format
            org.gapvault.core.chain.PrivateKeyError.HEX_OR_WIF -> R.string.pkey_err_hex_or_wif
            org.gapvault.core.chain.PrivateKeyError.HEX_OR_BASE58 -> R.string.pkey_err_hex_or_base58
            org.gapvault.core.chain.PrivateKeyError.SECP_SIZE -> R.string.pkey_err_secp_size
            org.gapvault.core.chain.PrivateKeyError.SECP_RANGE -> R.string.pkey_err_secp_range
            org.gapvault.core.chain.PrivateKeyError.ED_SIZE -> R.string.pkey_err_ed_size
            org.gapvault.core.chain.PrivateKeyError.ED_PUB_MISMATCH -> R.string.pkey_err_ed_pub_mismatch
            org.gapvault.core.chain.PrivateKeyError.WIF_LEN -> R.string.pkey_err_wif_len
            org.gapvault.core.chain.PrivateKeyError.WIF_VER -> R.string.pkey_err_wif_ver
            org.gapvault.core.chain.PrivateKeyError.WIF_COMP -> R.string.pkey_err_wif_comp
            org.gapvault.core.chain.PrivateKeyError.ARRAY_LEN -> R.string.pkey_err_array_len
            org.gapvault.core.chain.PrivateKeyError.ARRAY_ELEM -> R.string.pkey_err_array_elem
            org.gapvault.core.chain.PrivateKeyError.ED_SEED_SIZE -> R.string.pkey_err_ed_seed_size
        }
        return app.getString(res)
    }

    /** 导入指定链私钥，仅保存地址供展示与导出。 */
    fun importPrivateKey(label: String, chain: Chain, text: String, onResult: (Boolean) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.importPrivateKey(label, chain, text) }
            }
            busy = false
            result.onSuccess {
                message = getApplication<Application>()
                    .getString(R.string.core_private_key_imported, it.account.chain.displayName)
                refresh()
            }.onFailure {
                message = privateKeyErrorMessage(it)
            }
            onResult(result.isSuccess)
        }
    }

    fun deletePrivateKey(id: String, grant: AuthGrant, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.deletePrivateKey(id, grant) }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_private_key_delete_failed) }
            refresh()
            onResult(result.isSuccess)
        }
    }

    /** 导出所选钱包的公钥配置与全部导入账户，供观察端扫码导入。 */
    fun exportWallets(
        ids: Collection<String>,
        selectedSeedAddresses: Set<String> = emptySet()
    ): String {
        val selected = wallets.filter { it.id in ids }
        val selectedSingle = singleSigWallets.filter { it.id in ids }
        val imported = runCatching { session.importedAccounts() }.getOrDefault(emptyList())
        // 勾选的种子地址作为独立账户随载荷导出，查看端按地址展示。
        val seedAccounts = seedAccountMap.flatMap { (seedId, entries) ->
            val seedLabel = seeds.firstOrNull { it.id == seedId }?.label.orEmpty().ifBlank { "Seed" }
            entries.filter { it.address in selectedSeedAddresses }.mapNotNull { entry ->
                val account = runCatching {
                    session.deriveSeedAccount(seedId, entry.chain, entry.index)
                }.getOrNull() ?: return@mapNotNull null
                ImportedAccount(
                    id = "seed-$seedId-${entry.chain.id}-${entry.index}",
                    label = "$seedLabel · ${entry.chain.displayName} #${entry.index}",
                    account = account
                )
            }
        }
        val accounts = imported + seedAccounts
        require(selected.isNotEmpty() || selectedSingle.isNotEmpty() || accounts.isNotEmpty()) {
            getApplication<Application>().getString(R.string.core_select_wallet_required)
        }
        val payload = WatchExport.encode(
            wallets = selected.map { wallet ->
                val evmAddress = runCatching {
                    session.chainAccounts(wallet.localSeedId)
                        .firstOrNull { it.chain == Chain.EVM }?.address
                }.getOrNull()
                ExportedWallet(
                    label = wallet.label,
                    scriptType = wallet.scriptType,
                    threshold = wallet.threshold,
                    publicKeys = wallet.cosignerPublicKeys,
                    network = wallet.network,
                    evmAddress = evmAddress,
                    accounts = runCatching { session.chainAccounts(wallet.localSeedId) }
                        .getOrDefault(emptyList())
                )
            },
            accounts = accounts,
            singleSigWallets = selectedSingle.map { wallet ->
                ExportedSingleSig(
                    label = wallet.label,
                    network = wallet.network,
                    addressType = wallet.addressType,
                    receiveDescriptor = wallet.receiveDescriptor,
                    changeDescriptor = wallet.changeDescriptor,
                    accounts = runCatching { session.chainAccounts(wallet.localSeedId) }
                        .getOrDefault(emptyList())
                )
            }
        )
        // 导出成功不再弹 Notice：导出二维码界面本身就是结果反馈。
        return payload
    }

    fun receiveAddress(profile: WalletProfile): String? =
        runCatching { session.receiveAddress(profile, 0) }.getOrNull()

    fun walletAddress(profile: WalletProfile, kind: String, index: Int): VaultSession.AddressEntry? =
        runCatching { session.walletAddress(profile, kind, index) }.getOrNull()

    /** 仅修改名称时保留已有备注。 */
    fun renameAddress(walletId: String, kind: String, index: Int, label: String) {
        renameAddress(walletId, kind, index, label, addressNote(walletId, kind, index))
    }

    /** 保存 BTC 地址名称与备注；留空恢复默认名称。 */
    fun renameAddress(
        walletId: String,
        kind: String,
        index: Int,
        label: String,
        note: String
    ) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    session.renameAddress(walletId, kind, index, label, note)
                }
            }.onFailure { message = it.message ?: getApplication<Application>().getString(R.string.core_address_label_save_failed) }
            refresh()
        }
    }

    // ---- 签名流程 ----

    fun onPsbtDecoded(psbtBase64: String) {
        resetTransaction()
        pendingPsbt = psbtBase64
        viewModelScope.launch {
            // PSBT 解码与钱包匹配涉及 BDK 实例创建，放到后台线程避免阻塞界面。
            val outcome = withContext(Dispatchers.Default) {
                runCatching {
                    val matched = WalletMatcher.match(session.wallets(), psbtBase64)
                    val singleMatched = runCatching {
                        WalletMatcher.matchSingleSig(session.singleSigWallets(), psbtBase64)
                    }.getOrDefault(emptyList())
                    PsbtMatch(matched, singleMatched, null)
                }.getOrElse { error ->
                    PsbtMatch(
                        emptyList(),
                        emptyList(),
                        getApplication<Application>()
                            .getString(R.string.core_psbt_parse_failed, error.message)
                    )
                }
            }
            if (pendingPsbt != psbtBase64) return@launch
            matches = outcome.wallets
            singleSigMatches = outcome.singleSig
            outcome.error?.let { reviewError = it }
            val total = outcome.wallets.size + outcome.singleSig.size
            when {
                total == 0 ->
                    if (reviewError == null) reviewError =
                        getApplication<Application>().getString(R.string.core_no_wallet_matched)
                outcome.wallets.size == 1 && outcome.singleSig.isEmpty() ->
                    selectWallet(outcome.wallets.single())
                outcome.singleSig.size == 1 && outcome.wallets.isEmpty() ->
                    selectSingleSig(outcome.singleSig.single())
                else -> {
                    selectedWallet = null
                    selectedSingleSig = null
                    reviewError = getApplication<Application>()
                        .getString(R.string.core_multiple_wallets_matched, total)
                }
            }
        }
    }

    private data class PsbtMatch(
        val wallets: List<WalletProfile>,
        val singleSig: List<BtcSingleSigProfile>,
        val error: String?
    )

    fun selectWallet(profile: WalletProfile) {
        val psbt = pendingPsbt ?: return
        selectedWallet = profile
        selectedSingleSig = null
        singleSigReview = null
        review = null
        reviewError = null
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.review(profile, psbt) }
            }
            result.onSuccess { review = it }
                .onFailure { reviewError = it.message ?: getApplication<Application>().getString(R.string.core_tx_parse_failed) }
        }
    }

    fun selectSingleSig(profile: BtcSingleSigProfile) {
        val psbt = pendingPsbt ?: return
        selectedSingleSig = profile
        selectedWallet = null
        review = null
        singleSigReview = null
        reviewError = null
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { session.reviewSingleSig(profile, psbt) }
            }
            result.onSuccess { singleSigReview = it }
                .onFailure { reviewError = it.message ?: getApplication<Application>().getString(R.string.core_tx_parse_failed) }
        }
    }

    fun signSelected(acknowledgeRisks: Boolean, onResult: (String?) -> Unit) {
        val profile = selectedWallet
        val psbt = pendingPsbt
        if (profile == null || psbt == null) {
            onResult(null)
            return
        }
        if (signing) return
        signing = true
        reviewError = null
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) {
                    session.sign(profile, psbt, acknowledgeRisks)
                }
            }
            signing = false
            result.onSuccess { signedPsbt = it }
                .onFailure { reviewError = it.message ?: getApplication<Application>().getString(R.string.core_sign_failed) }
            refresh()
            onResult(result.getOrNull())
        }
    }

    fun signSingleSigSelected(acknowledgeRisks: Boolean, onResult: (String?) -> Unit) {
        val profile = selectedSingleSig
        val psbt = pendingPsbt
        if (profile == null || psbt == null) {
            onResult(null)
            return
        }
        if (signing) return
        signing = true
        reviewError = null
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) {
                    session.signSingleSig(profile, psbt, acknowledgeRisks)
                }
            }
            signing = false
            result.onSuccess { signedPsbt = it }
                .onFailure { reviewError = it.message ?: getApplication<Application>().getString(R.string.core_sign_failed) }
            refresh()
            onResult(result.getOrNull())
        }
    }

    fun signingLabel(): String =
        selectedWallet?.label ?: selectedSingleSig?.label.orEmpty()

    fun resetTransaction() {
        pendingPsbt = null
        matches = emptyList()
        singleSigMatches = emptyList()
        selectedWallet = null
        selectedSingleSig = null
        review = null
        singleSigReview = null
        reviewError = null
        signedPsbt = null
        signing = false
    }

    // ---- dApp 请求 ----

    fun onDappRaw(raw: String) {
        val text = raw.trim()
        if (text.startsWith(MoneroQr.UNSIGNED_PREFIX)) {
            onMoneroUnsigned(text)
            return
        }
        val request = runCatching { DappDecoder.decode(text) }.getOrElse {
            message = it.message ?: getApplication<Application>().getString(R.string.core_dapp_parse_failed)
            return
        }
        dappRaw = text
        dappRequest = request
        dappSigned = null
        dappSeedId = null
        dappKeyId = null
        dappSeedIndex = 0
        dappAccount = null
        dappError = null
        dappDigest = sha256Hex(text)
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching { session.matchDappAccount(text, request) }
            }
            if (dappRaw != text) return@launch
            result.onSuccess { account ->
                dappAccount = account
                dappSeedId = account.seedId
                dappKeyId = account.keyId
                dappSeedIndex = account.seedIndex
            }.onFailure {
                dappError = it.message ?: getApplication<Application>().getString(R.string.core_dapp_no_match)
            }
        }
    }

    fun resetDapp() {
        dappRaw = null
        dappRequest = null
        dappSigned = null
        dappSigning = false
        dappSeedId = null
        dappKeyId = null
        dappSeedIndex = 0
        dappAccount = null
        dappError = null
        dappDigest = null
    }

    // ---- Monero 离线签名 ----

    fun onMoneroUnsigned(text: String) {
        val decoded = MoneroQr.decodeUnsigned(text)
        if (decoded == null) {
            message = getApplication<Application>().getString(R.string.core_monero_parse_failed)
            return
        }
        resetTransaction()
        resetDapp()
        resetMonero()
        moneroPendingText = text
        moneroAddress = decoded.first
        val (address, txSet) = decoded
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.Default) {
                runCatching { session.prepareMoneroSign(address, txSet) }
            }
            if (moneroPendingText != text) return@launch
            outcome.onSuccess { moneroReview = it }
                .onFailure {
                    moneroError = it.message
                        ?: getApplication<Application>().getString(R.string.core_monero_parse_failed)
                }
        }
    }

    /** 使用已核对的交易集签名；调用方须先完成二次认证。 */
    fun signMonero(acknowledgeRisks: Boolean, onResult: (Boolean) -> Unit = {}) {
        if (moneroReview == null) {
            message = moneroError
                ?: getApplication<Application>().getString(R.string.core_monero_not_ready)
            onResult(false)
            return
        }
        if (moneroSigning) return
        moneroSigning = true
        moneroError = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching { session.signMonero(acknowledgeRisks) }
            }
            moneroSigning = false
            result.onSuccess {
                moneroSigned = it
                refresh()
            }.onFailure {
                moneroError = it.message
                    ?: getApplication<Application>().getString(R.string.core_monero_sign_failed)
                message = moneroError
            }
            onResult(result.isSuccess)
        }
    }

    fun moneroSignedEnvelope(): String? = moneroSigned?.let { MoneroQr.encodeSigned(it) }

    fun resetMonero() {
        moneroPendingText = null
        moneroAddress = null
        moneroReview = null
        moneroSigned = null
        moneroSigning = false
        moneroError = null
        viewModelScope.launch(Dispatchers.Default) { runCatching { session.cancelMoneroSign() } }
    }

    private fun sha256Hex(text: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** 用自动匹配的账户签名；调用方须先完成身份验证。 */
    fun signDapp(acknowledgeRisks: Boolean, onResult: (Boolean) -> Unit = {}) {
        val raw = dappRaw ?: run { onResult(false); return }
        if (dappAccount == null || (dappKeyId == null && dappSeedId == null)) {
            message = dappError ?: getApplication<Application>().getString(R.string.core_dapp_account_unknown)
            onResult(false)
            return
        }
        if (dappDigest != null && sha256Hex(raw) != dappDigest) {
            message = getApplication<Application>().getString(R.string.core_dapp_request_changed)
            onResult(false)
            return
        }
        if (dappSigning) return
        dappSigning = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    session.signDapp(
                        seedId = dappSeedId,
                        keyId = dappKeyId,
                        raw = raw,
                        acknowledgeRisks = acknowledgeRisks,
                        seedIndex = dappSeedIndex
                    )
                }
            }
            dappSigning = false
            result.onSuccess {
                dappSigned = it
                refresh()
            }.onFailure {
                message = it.message ?: getApplication<Application>().getString(R.string.core_dapp_sign_failed)
            }
            onResult(result.isSuccess)
        }
    }

    fun dappSignatureEnvelope(): String? =
        dappSigned?.let { DappEnvelope.encodeSignature(it) }

    private fun refresh() {
        if (!session.isUnlocked) {
            seeds = emptyList()
            wallets = emptyList()
            singleSigWallets = emptyList()
            importedKeys = emptyList()
            records = emptyList()
            addressLabels = emptyMap()
            addressNotes = emptyMap()
            seedAccountMap = emptyMap()
            seedHiddenNetworks = emptyMap()
            authPolicy = AuthPolicy()
            return
        }
        seeds = runCatching { session.seeds() }.getOrDefault(emptyList())
        wallets = runCatching { session.wallets() }.getOrDefault(emptyList())
        singleSigWallets = runCatching { session.singleSigWallets() }.getOrDefault(emptyList())
        importedKeys = runCatching { session.importedAccounts() }.getOrDefault(emptyList())
        records = runCatching { session.records() }.getOrDefault(emptyList())
        addressLabels = runCatching { session.addressLabels() }.getOrDefault(emptyMap())
        addressNotes = runCatching { session.addressNoteMap() }.getOrDefault(emptyMap())
        seedAccountMap = seeds.associate { seed ->
            seed.id to Chain.derivableChains.flatMap { chain ->
                runCatching { session.seedAccountList(seed.id, chain) }.getOrDefault(emptyList())
            }
        }
        seedHiddenNetworks = seeds.associate { seed ->
            seed.id to runCatching { session.hiddenNetworks(seed.id) }.getOrDefault(emptySet())
        }
        authPolicy = runCatching { session.authPolicy() }.getOrDefault(AuthPolicy())
    }

    override fun onCleared() {
        session.lock()
        super.onCleared()
    }
}
