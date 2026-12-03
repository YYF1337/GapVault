package org.gapvault.cold.ui

import org.gapvault.shared.ui.*

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.gapvault.cold.ColdViewModel
import org.gapvault.cold.R
import org.gapvault.cold.auth.SensitiveAction
import org.gapvault.cold.vault.BackupType
import org.gapvault.cold.vault.SeedRecord
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.backup.bip39.Bip39
import org.gapvault.core.backup.bip39.Bip39Wordlist
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Chain
import org.gapvault.core.network.NetworkDescriptor
import org.gapvault.core.chain.ImportedAccount
import org.gapvault.core.vault.BtcDerivation
import org.gapvault.core.vault.WalletProfile

@Composable
internal fun WalletScreen(vm: ColdViewModel) {
    val ctx = LocalContext.current
    var revealSeed by remember { mutableStateOf<SeedRecord?>(null) }
    var revealNeedsAuth by remember { mutableStateOf(true) }
    var revealedSeed by remember { mutableStateOf<RevealedSeed?>(null) }
    var showRenderedSeed by remember { mutableStateOf<SeedRecord?>(null) }
    var showCreateSeed by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var showWizard by remember { mutableStateOf(false) }
    var detailWallet by remember { mutableStateOf<WalletProfile?>(null) }
    var showImportKey by remember { mutableStateOf(false) }
    var deletingKey by remember { mutableStateOf<ImportedAccount?>(null) }
    var pendingDeleteSeed by remember { mutableStateOf<SeedRecord?>(null) }
    var pendingDeleteKey by remember { mutableStateOf<ImportedAccount?>(null) }
    var detailSeed by remember { mutableStateOf<SeedRecord?>(null) }
    var detailKey by remember { mutableStateOf<ImportedAccount?>(null) }
    var deletingSeed by remember { mutableStateOf<SeedRecord?>(null) }

    // 种子详情为全屏页面，覆盖钱包页主内容。
    detailSeed?.let { seed ->
        SeedDetailScreen(vm, seed) { detailSeed = null }
        return
    }

    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        VaultHero(vm)
        SectionHeader(
            stringResource(R.string.walletsc_seed_section_title),
            subtitle = stringResource(R.string.walletsc_seed_section_subtitle)
        )
        if (vm.seeds.isEmpty()) {
            EmptyHint(stringResource(R.string.walletsc_seed_empty_hint))
        }
        vm.seeds.forEach { seed ->
            SeedCard(
                seed = seed,
                onDetail = { detailSeed = seed },
                onReveal = {
                    revealSeed = seed
                    revealNeedsAuth = true
                },
                onDelete = { deletingSeed = seed }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GvPrimaryButton(
                text = stringResource(R.string.walletsc_create_seed),
                onClick = { showCreateSeed = true },
                icon = Icons.Outlined.Add,
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.walletsc_import_or_restore),
                onClick = { showImport = true },
                modifier = Modifier.weight(1f)
            )
        }

        SectionHeader(
            stringResource(R.string.walletsc_wallet_section_title),
            subtitle = stringResource(R.string.walletsc_wallet_section_subtitle)
        )
        if (vm.wallets.isEmpty()) {
            EmptyHint(stringResource(R.string.walletsc_wallet_empty_hint))
        }
        vm.wallets.forEach { wallet ->
            WalletCard(wallet = wallet, onDetail = { detailWallet = wallet })
        }
        GvPrimaryButton(
            text = stringResource(R.string.walletsc_create_multisig_wallet),
            onClick = { showWizard = true },
            enabled = vm.seeds.isNotEmpty(),
            icon = Icons.Outlined.Add,
            modifier = Modifier.fillMaxWidth()
        )
        SectionHeader(
            stringResource(R.string.walletsc_import_key_section_title),
            subtitle = stringResource(R.string.walletsc_import_key_section_subtitle)
        )
        if (vm.importedKeys.isEmpty()) {
            EmptyHint(stringResource(R.string.walletsc_import_key_empty_hint))
        }
        vm.importedKeys.forEach { entry ->
            GvCard(padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.label,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    StatusTag(
                        entry.account.chain.displayName,
                        container = MaterialTheme.colorScheme.surfaceContainerHigh,
                        content = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    entry.account.address,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GvSecondaryButton(
                        text = stringResource(R.string.walletsc_details),
                        onClick = { detailKey = entry },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { deletingKey = entry }) {
                        Text(stringResource(R.string.walletsc_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        GvSecondaryButton(
            text = stringResource(R.string.walletsc_import_key_by_chain),
            onClick = { showImportKey = true },
            icon = Icons.Outlined.Key,
            modifier = Modifier.fillMaxWidth()
        )
    }

    revealSeed?.let { seed ->
        if (revealNeedsAuth) {
            SensitiveActionGate(
                title = stringResource(R.string.walletsc_reveal_seed_title),
                vm = vm,
                action = SensitiveAction.EXPORT_SEED,
                onDismiss = { revealSeed = null },
                onAuthorized = { grant ->
                    if (grant != null) {
                        val words = vm.seedBackupWords(seed.id, grant).orEmpty()
                        val shares = if (seed.backupType == BackupType.SHAMIR) {
                            vm.shamirBackupShares(seed.id, grant).orEmpty()
                        } else {
                            emptyList()
                        }
                        val passphrase = if (seed.hasPassphrase) vm.seedPassphrase(seed.id, grant).orEmpty() else ""
                        revealedSeed = RevealedSeed(seed, words, shares, passphrase)
                    }
                    revealSeed = null
                }
            )
        } else {
            SeedBackupDialog(seed, onDismiss = { revealSeed = null })
        }
    }
    revealedSeed?.let {
        RevealedSeedDialog(it, onDismiss = { revealedSeed = null })
    }
    showRenderedSeed?.let { SeedBackupDialog(it, onDismiss = { showRenderedSeed = null }) }
    if (showCreateSeed) {
        SeedCreationDialog(
            vm = vm,
            onDismiss = { showCreateSeed = false },
            onCreated = { seed ->
                showCreateSeed = false
                showRenderedSeed = seed
            }
        )
    }
    if (showImport) {
        ImportSeedDialog(
            vm = vm,
            onDismiss = { showImport = false },
            onImported = { seed ->
                // 导入流程不再弹出备份展示：导入的助记词由用户自行持有，
                // 创建流程仍保留备份确认（showRenderedSeed）。
                showImport = false
                vm.showMessage(ctx.getString(R.string.walletsc_seed_imported_msg, seed.label))
            }
        )
    }
    if (showWizard) {
        WalletWizardDialog(vm, onDismiss = { showWizard = false })
    }
    detailWallet?.let { profile ->
        WalletDetailDialog(vm, profile, onDismiss = { detailWallet = null })
    }
    if (showImportKey) {
        ImportKeyDialog(vm, onDismiss = { showImportKey = false })
    }
    deletingSeed?.let { seed ->
        AlertDialog(
            onDismissRequest = { deletingSeed = null },
            title = { Text(stringResource(R.string.walletsc_delete_seed_title)) },
            text = {
                Text(
                    stringResource(R.string.walletsc_delete_seed_message, seed.label)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteSeed = seed
                    deletingSeed = null
                }) { Text(stringResource(R.string.walletsc_confirm_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingSeed = null }) { Text(stringResource(R.string.walletsc_cancel)) }
            }
        )
    }
    deletingKey?.let { entry ->
        AlertDialog(
            onDismissRequest = { deletingKey = null },
            title = { Text(stringResource(R.string.walletsc_delete_key_title)) },
            text = { Text(stringResource(R.string.walletsc_delete_key_message, entry.label)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteKey = entry
                    deletingKey = null
                }) { Text(stringResource(R.string.walletsc_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deletingKey = null }) { Text(stringResource(R.string.walletsc_cancel)) }
            }
        )
    }
    pendingDeleteSeed?.let { seed ->
        SensitiveActionGate(
            title = stringResource(R.string.walletsc_delete_seed_title),
            vm = vm,
            action = SensitiveAction.DELETE_SEED,
            onDismiss = { pendingDeleteSeed = null },
            onAuthorized = { grant ->
                if (grant != null) vm.deleteSeed(seed.id, grant)
                pendingDeleteSeed = null
            }
        )
    }
    pendingDeleteKey?.let { entry ->
        SensitiveActionGate(
            title = stringResource(R.string.walletsc_delete_key_title),
            vm = vm,
            action = SensitiveAction.DELETE_PRIVATE_KEY,
            onDismiss = { pendingDeleteKey = null },
            onAuthorized = { grant ->
                if (grant != null) vm.deletePrivateKey(entry.id, grant)
                pendingDeleteKey = null
            }
        )
    }
    detailKey?.let { entry ->
        KeyDetailDialog(vm, entry, onDismiss = { detailKey = null })
    }
}

/** 导出载荷的滚动二维码展示；冷端主页与管理页共用。 */
@Composable
internal fun ExportPayloadQrDialog(payload: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedQr(payload)
                Text(
                    stringResource(R.string.walletsc_export_hint),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_done)) }
        }
    )
}

@Composable
private fun VaultHero(vm: ColdViewModel) {
    GvHeroCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.walletsc_hero_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    androidx.compose.ui.res.pluralStringResource(
                        R.plurals.walletsc_wallet_count, vm.wallets.size, vm.wallets.size
                    ) + " · " + androidx.compose.ui.res.pluralStringResource(
                        R.plurals.walletsc_seed_count, vm.seeds.size, vm.seeds.size
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    stringResource(R.string.walletsc_hero_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            GvBrandMark(46.dp)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroStatPill("${vm.records.size}", stringResource(R.string.walletsc_stat_sign_records))
            HeroStatPill("${vm.seeds.count { it.backupType == BackupType.SHAMIR }}", "SLIP-39")
            HeroStatPill("${vm.importedKeys.size}", stringResource(R.string.walletsc_stat_imported_keys))
        }
    }
}

@Composable
private fun RowScope.HeroStatPill(value: String, label: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        modifier = Modifier.weight(1f)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SeedCard(
    seed: SeedRecord,
    onDetail: () -> Unit,
    onReveal: () -> Unit,
    onDelete: () -> Unit
) {
    val shamir = seed.backupType == BackupType.SHAMIR
    GvCard(padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (shamir) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (shamir) Icons.Outlined.GridView else Icons.Outlined.Key,
                        contentDescription = null,
                        tint = if (shamir) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(seed.label, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusTag(
                        if (shamir) {
                            "SLIP-39 ${seed.shamirThreshold}-of-${seed.shamirTotal}"
                        } else {
                            "BIP-39"
                        },
                        container = if (shamir) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        content = if (shamir) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                    StatusTag(
                        stringResource(R.string.walletsc_stat_words, seed.wordCount),
                        container = MaterialTheme.colorScheme.surfaceContainerHigh,
                        content = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GvSecondaryButton(
                text = stringResource(R.string.walletsc_address_details),
                onClick = onDetail,
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.walletsc_view_backup),
                onClick = onReveal,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDelete) {
                Text(stringResource(R.string.walletsc_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun WalletCard(wallet: WalletProfile, onDetail: () -> Unit) {
    GvCard(onClick = onDetail, padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChainIcon(Chain.BTC, R.drawable.ic_chain_btc, size = 46.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(wallet.label, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusTag(
                        "${wallet.threshold}-of-${wallet.cosignerPublicKeys.size}",
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    StatusTag(
                        wallet.scriptType.tagName(),
                        container = MaterialTheme.colorScheme.surfaceContainerHigh,
                        content = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "${wallet.network.displayName(LocalContext.current)} · ${wallet.derivationPath}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = stringResource(R.string.walletsc_details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

internal data class RevealedSeed(
    val seed: SeedRecord,
    val words: List<String>,
    val shares: List<String>,
    val passphrase: String = ""
)

@Composable
internal fun SeedBackupDialog(seed: SeedRecord, onDismiss: () -> Unit) {
    RevealedSeedDialog(
        RevealedSeed(
            seed = seed,
            words = seed.wordList(),
            shares = seed.shamirShares.map { String(it, Charsets.UTF_8) },
            passphrase = if (seed.hasPassphrase) seed.passphraseText() else ""
        ),
        onDismiss
    )
}

@Composable
internal fun RevealedSeedDialog(revealed: RevealedSeed, onDismiss: () -> Unit) {
    var confirmed by remember(revealed.seed) { mutableStateOf(false) }
    var quiz by remember(revealed.seed) { mutableStateOf(false) }
    val seed = revealed.seed
    if (quiz) {
        SeedBackupQuizDialog(
            words = revealed.words,
            passphrase = revealed.passphrase,
            onDismiss = { quiz = false }
        )
        return
    }
    if (!confirmed) {
        SensitiveWarningDialog(
            title = stringResource(R.string.walletsc_reveal_backup_title, seed.label),
            message = if (seed.backupType == BackupType.SHAMIR) {
                stringResource(
                    R.string.walletsc_reveal_shamir_message,
                    seed.shamirTotal,
                    seed.shamirThreshold
                )
            } else {
                stringResource(R.string.walletsc_reveal_bip39_message, seed.wordCount)
            },
            onConfirm = { confirmed = true },
            onDismiss = onDismiss
        )
        return
    }
    if (seed.backupType == BackupType.SHAMIR) {
        ShamirBackupDialog(
            seed,
            revealed.shares,
            revealed.passphrase,
            onDismiss,
            onVerify = { quiz = true }
        )
    } else {
        SeedWordsDialog(
            seed,
            revealed.words,
            revealed.passphrase,
            onDismiss,
            onVerify = { quiz = true }
        )
    }
}

/**
 * 备份验证测验（对标 AirGap/Keystone 的 backup verification）：
 * 随机抽取 2 个位置，从 6 个候选词中选出正确单词；全部答对即确认备份可用。
 * 候选词取自 BIP-39 词表，干扰项不与正确词重复。
 */
@Composable
private fun SeedBackupQuizDialog(
    words: List<String>,
    passphrase: String,
    onDismiss: () -> Unit
) {
    val random = remember { java.security.SecureRandom() }
    val totalRounds = 2
    var round by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }

    fun newRoundIndices(): List<Int> {
        val positions = List(words.size) { it }.shuffled(random).take(totalRounds)
        return positions
    }
    val positions = remember(words) { List(words.size) { it }.shuffled(random).take(totalRounds) }
    val position = positions.getOrNull(round)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_quiz_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    completed -> {
                        Text(
                            stringResource(R.string.walletsc_quiz_done),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (passphrase.isNotEmpty()) {
                            Text(
                                stringResource(R.string.walletsc_quiz_passphrase_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    failed -> {
                        Text(
                            stringResource(R.string.walletsc_quiz_wrong),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = {
                            failed = false
                            round = 0
                        }) { Text(stringResource(R.string.walletsc_quiz_retry)) }
                    }
                    position != null -> {
                        Text(
                            stringResource(R.string.walletsc_quiz_question, round + 1, totalRounds, position + 1),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val distractors = remember(position) {
                            buildList {
                                while (size < 5) {
                                    val w: String = Bip39Wordlist.wordAt(random.nextInt(Bip39Wordlist.size))
                                    val target: String = words[position]
                                    if (w != target && w !in this) add(w)
                                }
                            }.shuffled(random)
                        }
                        val options: List<String> = remember(distractors) {
                            (distractors + words[position]).shuffled(random)
                        }
                        options.forEach { option ->
                            OutlinedButton(
                                onClick = {
                                    if (option == words[position]) {
                                        if (round + 1 >= totalRounds) completed = true else round += 1
                                    } else {
                                        failed = true
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(option, fontFamily = FontFamily.Monospace) }
                        }
                    }
                    else -> onDismiss()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_cancel)) }
        }
    )
}

@Composable
private fun SeedWordsDialog(
    seed: SeedRecord,
    words: List<String>,
    passphrase: String,
    onDismiss: () -> Unit,
    onVerify: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_seed_words_title, seed.label)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.walletsc_words_offline_warning),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.padding(4.dp))
                if (passphrase.isNotEmpty()) {
                    Text(
                        stringResource(R.string.walletsc_backup_passphrase_label, passphrase),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(Modifier.padding(4.dp))
                }
                // 两列布局：3 列时长单词（account/version/acoustic）会换行错位，影响抄写。
                words.chunked(2).forEachIndexed { row, group ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        group.forEachIndexed { column, word ->
                            Text(
                                "${row * 2 + column + 1}. $word",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        repeat(2 - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onVerify) { Text(stringResource(R.string.walletsc_quiz_open)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_backed_up_offline)) }
            }
        }
    )
}

@Composable
private fun ShamirBackupDialog(
    seed: SeedRecord,
    shares: List<String>,
    passphrase: String,
    onDismiss: () -> Unit,
    onVerify: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_shamir_title, seed.label)) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        R.string.walletsc_shamir_warning,
                        seed.shamirTotal,
                        seed.shamirThreshold
                    ),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
                if (passphrase.isNotEmpty()) {
                    Text(
                        stringResource(R.string.walletsc_backup_passphrase_label, passphrase),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(Modifier.padding(4.dp))
                }
                shares.forEachIndexed { index, share ->
                    GvCard(
                        Modifier.padding(vertical = 4.dp),
                        padding = androidx.compose.foundation.layout.PaddingValues(12.dp)
                    ) {
                        Text(
                            stringResource(
                                R.string.walletsc_shard_index,
                                index + 1,
                                shares.size
                            ),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            share,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onVerify) { Text(stringResource(R.string.walletsc_quiz_open)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_backed_up_offline)) }
            }
        }
    )
}

@Composable
private fun SeedCreationDialog(
    vm: ColdViewModel,
    onDismiss: () -> Unit,
    onCreated: (SeedRecord) -> Unit
) {
    val ctx = LocalContext.current
    var label by remember { mutableStateOf("") }
    var backupType by remember { mutableStateOf(BackupType.NORMAL) }
    var wordCount by remember { mutableStateOf(24) }
    var thresholdText by remember { mutableStateOf("2") }
    var totalText by remember { mutableStateOf("3") }
    var passphrase by remember { mutableStateOf("") }
    var passphraseVisible by remember { mutableStateOf(false) }
    var diceRolls by remember { mutableStateOf("") }
    var showDice by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val totalValue = totalText.toIntOrNull()
    val thresholdValue = thresholdText.toIntOrNull()
    val shamirValid = totalValue != null && totalValue in 2..16 &&
        thresholdValue != null && thresholdValue in 2..totalValue
    val valid = backupType == BackupType.NORMAL || shamirValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_create_seed)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QrInputField(
                    value = label,
                    onValueChange = { label = it },
                    label = stringResource(R.string.walletsc_label_optional),
                    showQr = false,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(stringResource(R.string.walletsc_backup_type), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GvChip(
                        text = stringResource(R.string.walletsc_backup_bip39),
                        selected = backupType == BackupType.NORMAL,
                        onClick = { backupType = BackupType.NORMAL }
                    )
                    GvChip(
                        text = stringResource(R.string.walletsc_backup_shamir),
                        selected = backupType == BackupType.SHAMIR,
                        onClick = { backupType = BackupType.SHAMIR }
                    )
                }
                if (backupType == BackupType.SHAMIR) {
                    Text(
                        stringResource(R.string.walletsc_shamir_desc),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = totalText,
                            onValueChange = { totalText = it.filter(Char::isDigit).take(2) },
                            label = { Text(stringResource(R.string.walletsc_shard_total)) },
                            supportingText = { Text("2–16") },
                            isError = totalValue == null || totalValue !in 2..16,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = thresholdText,
                            onValueChange = { thresholdText = it.filter(Char::isDigit).take(2) },
                            label = { Text(stringResource(R.string.walletsc_recover_threshold)) },
                            supportingText = { Text(stringResource(R.string.walletsc_range_2_total)) },
                            isError = thresholdValue == null ||
                                totalValue == null ||
                                thresholdValue !in 2..totalValue,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (shamirValid && thresholdValue == totalValue) {
                        Text(
                            stringResource(R.string.walletsc_threshold_equals_total_warning),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (!shamirValid) {
                        Text(
                            stringResource(R.string.walletsc_shard_invalid_range),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                } else {
                    Text(stringResource(R.string.walletsc_phrase_backup), style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GvChip(
                            text = stringResource(R.string.walletsc_12_words),
                            selected = wordCount == 12,
                            onClick = { wordCount = 12 }
                        )
                        GvChip(
                            text = stringResource(R.string.walletsc_24_words),
                            selected = wordCount == 24,
                            onClick = { wordCount = 24 }
                        )
                    }
                }
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.walletsc_passphrase_label)) },
                    supportingText = { Text(stringResource(R.string.walletsc_passphrase_hint)) },
                    visualTransformation = if (passphraseVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { passphraseVisible = !passphraseVisible }) {
                            Icon(
                                if (passphraseVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(R.string.walletsc_toggle_visibility)
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { showDice = !showDice }) {
                    Text(
                        (if (showDice) "▾ " else "▸ ") +
                            stringResource(R.string.walletsc_dice_toggle)
                    )
                }
                if (showDice) {
                    val needRolls = if ((if (backupType == BackupType.SHAMIR) 24 else wordCount) == 12) 50 else 99
                    Text(
                        stringResource(R.string.walletsc_dice_hint, needRolls),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = diceRolls,
                        onValueChange = { diceRolls = it.filter { c -> c in '1'..'6' } },
                        label = { Text(stringResource(R.string.walletsc_dice_label)) },
                        supportingText = {
                            Text(stringResource(R.string.walletsc_dice_count, diceRolls.length, needRolls))
                        },
                        isError = diceRolls.length < needRolls,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val diceEntropy = if (showDice && diceRolls.isNotBlank()) {
                        runCatching {
                            Bip39.diceEntropy(
                                if (backupType == BackupType.SHAMIR) 24 else wordCount,
                                diceRolls,
                                java.security.SecureRandom()
                            )
                        }.getOrNull()
                    } else {
                        null
                    }
                    if (showDice && diceRolls.isNotBlank() && diceEntropy == null) {
                        error = ctx.getString(R.string.walletsc_dice_invalid)
                    } else {
                        vm.generateSeed(
                            label,
                            if (backupType == BackupType.SHAMIR) 24 else wordCount,
                            backupType,
                            thresholdValue ?: 2,
                            totalValue ?: 3,
                            passphrase.toCharArray(),
                            diceEntropy
                        ) { record ->
                            if (record != null) {
                                onCreated(record)
                            } else {
                                error = vm.message ?: ctx.getString(R.string.walletsc_generate_failed)
                            }
                        }
                    }
                }
            ) { Text(stringResource(R.string.walletsc_generate)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_cancel)) } }
    )
}

@Composable
private fun ImportSeedDialog(
    vm: ColdViewModel,
    onDismiss: () -> Unit,
    onImported: (SeedRecord) -> Unit
) {
    val ctx = LocalContext.current
    var label by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(BackupType.NORMAL) }
    var bip39Passphrase by remember { mutableStateOf("") }
    var bip39Visible by remember { mutableStateOf(false) }
    var shamirPassphrase by remember { mutableStateOf("") }
    var shamirVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_import_seed_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QrInputField(
                    value = label,
                    onValueChange = { label = it },
                    label = stringResource(R.string.walletsc_label_optional),
                    showQr = false,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GvChip(
                        text = stringResource(R.string.walletsc_backup_bip39),
                        selected = mode == BackupType.NORMAL,
                        onClick = { mode = BackupType.NORMAL }
                    )
                    GvChip(
                        text = stringResource(R.string.walletsc_backup_shamir),
                        selected = mode == BackupType.SHAMIR,
                        onClick = { mode = BackupType.SHAMIR }
                    )
                }
                QrInputField(
                    value = text,
                    onValueChange = { text = it },
                    label = if (mode == BackupType.SHAMIR) {
                        stringResource(R.string.walletsc_shamir_input_hint)
                    } else {
                        stringResource(R.string.walletsc_words_input_hint)
                    },
                    singleLine = false,
                    minLines = 3,
                    maxLines = 6,
                    appendOnScan = mode == BackupType.SHAMIR,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bip39Passphrase,
                    onValueChange = { bip39Passphrase = it },
                    label = { Text(stringResource(R.string.walletsc_passphrase_label)) },
                    supportingText = { Text(stringResource(R.string.walletsc_passphrase_hint)) },
                    visualTransformation = if (bip39Visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { bip39Visible = !bip39Visible }) {
                            Icon(
                                if (bip39Visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(R.string.walletsc_toggle_visibility)
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (mode == BackupType.SHAMIR) {
                    OutlinedTextField(
                        value = shamirPassphrase,
                        onValueChange = { shamirPassphrase = it },
                        label = { Text(stringResource(R.string.walletsc_slip39_passphrase_label)) },
                        supportingText = { Text(stringResource(R.string.walletsc_slip39_passphrase_hint)) },
                        visualTransformation = if (shamirVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { shamirVisible = !shamirVisible }) {
                                Icon(
                                    if (shamirVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = stringResource(R.string.walletsc_toggle_visibility)
                                )
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    val callback: (SeedRecord?) -> Unit = { record ->
                        if (record != null) {
                            text = ""
                            label = ""
                            onImported(record)
                        } else {
                            error = vm.message ?: ctx.getString(R.string.walletsc_import_failed)
                        }
                    }
                    if (mode == BackupType.SHAMIR) {
                        vm.importShamirSeed(
                            label,
                            text,
                            shamirPassphrase.toCharArray(),
                            bip39Passphrase.toCharArray(),
                            callback
                        )
                    } else {
                        vm.importSeed(label, text, bip39Passphrase.toCharArray(), callback)
                    }
                }
            ) {
                Text(
                    if (mode == BackupType.SHAMIR) {
                        stringResource(R.string.walletsc_restore)
                    } else {
                        stringResource(R.string.walletsc_import)
                    }
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_cancel)) } }
    )
}

@Composable
internal fun WalletWizardDialog(vm: ColdViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var label by remember { mutableStateOf("") }
    val network = BtcNetwork.MAINNET
    // 极简表单：脚本固定 P2WSH 原生多签、阈值默认 2、单种子自动选中；
    // 脚本类型 / 阈值 / 种子选择收进「高级选项」。
    var scriptType by remember { mutableStateOf(ScriptType.P2WSH) }
    var threshold by remember { mutableStateOf("2") }
    var seedId by remember { mutableStateOf(vm.seeds.firstOrNull()?.id ?: "") }
    var otherKeys by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val localKey = remember(seedId, network, scriptType) {
        if (seedId.isBlank()) null else vm.localKey(seedId, network, scriptType)
    }
    val otherCount = otherKeys.split('\n').count { it.trim().isNotEmpty() }
    val thresholdValue = threshold.toIntOrNull()
    val canCreate = localKey != null && otherCount >= 1 && thresholdValue != null &&
        thresholdValue in 1..(otherCount + 1)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_create_multisig_wallet)) },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QrInputField(
                    value = label,
                    onValueChange = { label = it },
                    label = stringResource(R.string.walletsc_wallet_name),
                    showQr = false,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    stringResource(R.string.walletsc_default_p2wsh_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (vm.seeds.size > 1) {
                    Text(stringResource(R.string.walletsc_local_seeds), style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        vm.seeds.forEach { seed ->
                            GvChip(
                                text = stringResource(R.string.walletsc_seed_chip_label, seed.label, seed.wordCount),
                                selected = seedId == seed.id,
                                onClick = { seedId = seed.id },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                QrInputField(
                    value = otherKeys,
                    onValueChange = { otherKeys = it },
                    label = stringResource(R.string.walletsc_other_cosigners_hint),
                    singleLine = false,
                    minLines = 3,
                    maxLines = 6,
                    appendOnScan = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.walletsc_cosigner_format_hint),
                    style = MaterialTheme.typography.labelSmall
                )

                TextButton(onClick = { showAdvanced = !showAdvanced }) {
                    Icon(
                        if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.walletsc_advanced_options))
                }
                if (showAdvanced) {
                    Text(
                        stringResource(R.string.walletsc_script_and_path),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ScriptType.values().forEach { option ->
                            GvChip(
                                text = "${option.displayName(LocalContext.current)} · " +
                                    BtcDerivation.accountPath(network, option),
                                selected = scriptType == option,
                                onClick = { scriptType = option },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.walletsc_path_fixed_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    QrInputField(
                        value = threshold,
                        onValueChange = { threshold = it.filter(Char::isDigit).take(2) },
                        label = stringResource(R.string.walletsc_threshold_m),
                        showQr = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canCreate,
                onClick = {
                    val value = thresholdValue ?: return@TextButton
                    val keys = otherKeys.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    vm.createWallet(label, network, scriptType, value, seedId, keys) { ok ->
                        if (ok) {
                            onDismiss()
                        } else {
                            error = vm.message ?: ctx.getString(R.string.walletsc_create_failed)
                        }
                    }
                }
            ) { Text(stringResource(R.string.walletsc_create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_cancel)) } }
    )
}

@Composable
internal fun ExportWalletsDialog(
    vm: ColdViewModel,
    onDismiss: () -> Unit,
    onExported: (String) -> Unit
) {
    val ctx = LocalContext.current
    val selected = remember {
        mutableStateOf((vm.wallets.map { it.id } + vm.singleSigWallets.map { it.id }).toSet())
    }
    var selectedAddresses by remember { mutableStateOf(emptySet<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val seedAddresses = vm.seedAccountMap.flatMap { (seedId, entries) ->
        val seedLabel = vm.seeds.firstOrNull { it.id == seedId }?.label.orEmpty().ifBlank { "Seed" }
        entries.map { entry ->
            Triple(
                "$seedLabel · ${entry.chain.displayName} #${entry.index}",
                entry.address,
                "${entry.address.take(12)}…${entry.address.takeLast(6)}"
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_export_to_watcher_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    stringResource(R.string.walletsc_export_pubkeys_only),
                    style = MaterialTheme.typography.bodySmall
                )
                vm.wallets.forEach { wallet ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val current = selected.value.toMutableSet()
                            if (!current.add(wallet.id)) current.remove(wallet.id)
                            selected.value = current
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = wallet.id in selected.value,
                            onCheckedChange = { checked ->
                                val current = selected.value.toMutableSet()
                                if (checked) current.add(wallet.id) else current.remove(wallet.id)
                                selected.value = current
                            }
                        )
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(wallet.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${wallet.threshold}-of-${wallet.cosignerPublicKeys.size} · " +
                                    wallet.scriptType.displayName(LocalContext.current),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                vm.singleSigWallets.forEach { wallet ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val current = selected.value.toMutableSet()
                            if (!current.add(wallet.id)) current.remove(wallet.id)
                            selected.value = current
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = wallet.id in selected.value,
                            onCheckedChange = { checked ->
                                val current = selected.value.toMutableSet()
                                if (checked) current.add(wallet.id) else current.remove(wallet.id)
                                selected.value = current
                            }
                        )
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(wallet.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${stringResource(R.string.hubsc_kind_single_sig)} · " +
                                    wallet.addressType.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (seedAddresses.isNotEmpty()) {
                    Text(
                        stringResource(R.string.walletsc_export_seed_addresses),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    seedAddresses.forEach { (label, address, shortAddress) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                selectedAddresses = if (address in selectedAddresses) {
                                    selectedAddresses - address
                                } else {
                                    selectedAddresses + address
                                }
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = address in selectedAddresses,
                                onCheckedChange = { checked ->
                                    selectedAddresses = if (checked) {
                                        selectedAddresses + address
                                    } else {
                                        selectedAddresses - address
                                    }
                                }
                            )
                            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    shortAddress,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
                if (vm.wallets.isEmpty() && vm.singleSigWallets.isEmpty() && seedAddresses.isEmpty()) {
                    Text(
                        stringResource(R.string.walletsc_export_keys_only_note, vm.importedKeys.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.value.isNotEmpty() || vm.importedKeys.isNotEmpty() ||
                    selectedAddresses.isNotEmpty(),
                onClick = {
                    runCatching { vm.exportWallets(selected.value, selectedAddresses) }
                        .onSuccess(onExported)
                        .onFailure { error = it.message ?: ctx.getString(R.string.walletsc_export_failed) }
                }
            ) { Text(stringResource(R.string.walletsc_generate_qr)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_cancel)) } }
    )
}

/** Chain → 图标资源映射；未配置图标的链返回 null，界面用代号圆形徽标兜底。 */
internal fun chainIconRes(chain: Chain): Int? = when (chain) {
    Chain.BTC -> R.drawable.ic_chain_btc
    Chain.EVM -> R.drawable.ic_chain_evm
    Chain.TRON -> R.drawable.ic_chain_tron
    Chain.COSMOS -> R.drawable.ic_chain_cosmos
    Chain.SOLANA -> R.drawable.ic_chain_solana
    Chain.XRP -> R.drawable.ic_chain_xrp
    Chain.TON -> R.drawable.ic_chain_ton
    Chain.LTC -> R.drawable.ic_chain_litecoin
    Chain.DOGE -> R.drawable.ic_chain_dogecoin
    Chain.BCH -> R.drawable.ic_chain_bitcoincash
    Chain.ZEC -> R.drawable.ic_chain_zcash
    Chain.XLM -> R.drawable.ic_chain_stellar
    Chain.XMR -> R.drawable.ic_chain_monero
    Chain.SUBSTRATE -> R.drawable.ic_chain_substrate
    Chain.CARDANO -> R.drawable.ic_chain_cardano
    Chain.SUI -> R.drawable.ic_chain_sui
    Chain.APTOS -> R.drawable.ic_chain_aptos
    Chain.CKB -> R.drawable.ic_chain_ckb
    Chain.FILECOIN -> R.drawable.ic_chain_fil
    Chain.NEAR -> R.drawable.ic_chain_near
    else -> null
}

/**
 * EVM 网络 → 专属图标（按 chainId）；非 EVM 或未配置时回落到所属链的图标。
 *
 * 与观察端同名函数保持同步，资源为 `res/drawable-nodpi/ic_net_<chainId>.png`。
 */
internal fun networkIconRes(network: NetworkDescriptor): Int? = when (network.evmChainId) {
    1L -> R.drawable.ic_net_1
    10L -> R.drawable.ic_net_10
    25L -> R.drawable.ic_net_25
    56L -> R.drawable.ic_net_56
    61L -> R.drawable.ic_net_61
    137L -> R.drawable.ic_net_137
    143L -> R.drawable.ic_net_143
    196L -> R.drawable.ic_net_196
    204L -> R.drawable.ic_net_204
    324L -> R.drawable.ic_net_324
    999L -> R.drawable.ic_net_999
    5000L -> R.drawable.ic_net_5000
    8453L -> R.drawable.ic_net_8453
    9745L -> R.drawable.ic_net_9745
    42161L -> R.drawable.ic_net_42161
    43114L -> R.drawable.ic_net_43114
    57073L -> R.drawable.ic_net_57073
    59144L -> R.drawable.ic_net_59144
    81457L -> R.drawable.ic_net_81457
    534352L -> R.drawable.ic_net_534352
    else -> chainIconRes(network.chain)
}

@Composable
private fun ImportKeyDialog(vm: ColdViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val chains = remember { Chain.values().filter { it.importable } }
    var chain by remember { mutableStateOf(Chain.EVM) }
    var label by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.walletsc_import_key_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.walletsc_select_chain), style = MaterialTheme.typography.labelMedium)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    chains.forEach { option ->
                        GvChip(
                            text = option.displayName,
                            selected = chain == option,
                            onClick = { chain = option },
                            leading = { ChainIcon(option, chainIconRes(option), size = 18.dp) }
                        )
                    }
                }
                QrInputField(
                    value = label,
                    onValueChange = { label = it },
                    label = stringResource(R.string.walletsc_label_optional),
                    showQr = false,
                    modifier = Modifier.fillMaxWidth()
                )
                QrInputField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = stringResource(R.string.walletsc_private_key),
                    isPassword = true,
                    singleLine = false,
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    when {
                        chain == org.gapvault.core.chain.Chain.XMR ->
                            stringResource(R.string.walletsc_key_hint_xmr)
                        chain.family == org.gapvault.core.chain.ChainFamily.SECP256K1 ->
                            stringResource(R.string.walletsc_key_hint_secp256k1)
                        chain.family == org.gapvault.core.chain.ChainFamily.ED25519 ->
                            stringResource(R.string.walletsc_key_hint_ed25519)
                        else -> ""
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (chain == Chain.TON) {
                    Text(
                        stringResource(R.string.walletsc_ton_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = secret.isNotBlank() && !vm.busy,
                onClick = {
                    vm.importPrivateKey(label, chain, secret) { ok ->
                        if (ok) {
                            onDismiss()
                        } else {
                            error = vm.message ?: ctx.getString(R.string.walletsc_import_failed)
                        }
                    }
                }
            ) { Text(stringResource(R.string.walletsc_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_cancel)) } }
    )
}

@Composable
private fun WalletDetailDialog(
    vm: ColdViewModel,
    profile: WalletProfile,
    onDismiss: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteGate by remember { mutableStateOf(false) }
    val address = remember(profile) { vm.receiveAddress(profile) }
    val receive = remember(profile) { profile.descriptor().receive() }
    val change = remember(profile) { profile.descriptor().change() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(profile.label) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "${profile.threshold}-of-${profile.cosignerPublicKeys.size} · " +
                        "${profile.network.displayName(LocalContext.current)} · ${profile.scriptType.displayName(LocalContext.current)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(stringResource(R.string.walletsc_local_fingerprint, profile.localFingerprint), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.walletsc_derivation_path, profile.derivationPath), style = MaterialTheme.typography.bodySmall)
                QrDataField(
                    label = stringResource(R.string.walletsc_receive_address),
                    value = address ?: stringResource(R.string.walletsc_derive_failed),
                    maxLines = 2
                )
                QrDataField(label = stringResource(R.string.walletsc_receive_descriptor), value = receive, maxLines = 3, sensitive = true)
                QrDataField(label = stringResource(R.string.walletsc_change_descriptor), value = change, maxLines = 3, sensitive = true)
                profile.cosignerPublicKeys.forEachIndexed { index, key ->
                    QrDataField(
                        label = stringResource(R.string.walletsc_cosigner_index, index + 1),
                        value = key,
                        maxLines = 2,
                        sensitive = true
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.walletsc_delete_wallet)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.walletsc_close)) } }
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.walletsc_delete_wallet)) },
            text = { Text(stringResource(R.string.walletsc_delete_wallet_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deleteGate = true
                }) { Text(stringResource(R.string.walletsc_confirm_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.walletsc_cancel)) }
            }
        )
    }
    if (deleteGate) {
        SensitiveActionGate(
            title = stringResource(R.string.walletsc_delete_wallet),
            vm = vm,
            action = SensitiveAction.DELETE_WALLET,
            onDismiss = { deleteGate = false },
            onAuthorized = { grant ->
                if (grant != null) vm.deleteWallet(profile.id, grant)
                deleteGate = false
                onDismiss()
            }
        )
    }
}
