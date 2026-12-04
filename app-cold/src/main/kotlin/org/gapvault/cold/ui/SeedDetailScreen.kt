package org.gapvault.cold.ui

import org.gapvault.shared.ui.*

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.gapvault.cold.ColdViewModel
import org.gapvault.cold.R
import org.gapvault.cold.auth.SensitiveAction
import org.gapvault.cold.vault.BackupType
import org.gapvault.cold.vault.SeedAccountEntry
import org.gapvault.cold.vault.SeedRecord
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ImportedAccount
import org.gapvault.core.network.NetworkCatalog

/**
 * 种子详情页：展示该助记词的全部链账户，页内切换链并派生新地址。
 * 导入私钥详情（KeyDetailDialog）也定义于此文件。
 */
@Composable
internal fun SeedDetailScreen(
    vm: ColdViewModel,
    seed: SeedRecord,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var chain by remember { mutableStateOf(Chain.EVM) }
    var qr by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renaming by remember { mutableStateOf<SeedAccountEntry?>(null) }
    var removing by remember { mutableStateOf<SeedAccountEntry?>(null) }
    var removingGate by remember { mutableStateOf<SeedAccountEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var managingNetworks by remember { mutableStateOf(false) }

    val accounts = vm.seedAccountsFor(seed.id, chain)
    val preview = remember(seed.id, chain, accounts.size) {
        if (accounts.isEmpty()) vm.deriveSeedAccount(seed.id, chain, 0) else null
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onDismiss,
                shape = MaterialTheme.shapes.medium
            ) { Text(stringResource(R.string.setsc_back)) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(seed.label, style = MaterialTheme.typography.titleLarge)
                Text(
                    (if (seed.backupType == BackupType.SHAMIR) {
                        if (seed.shamirTotal > 0) {
                            stringResource(
                                R.string.setsc_seed_meta_slip39,
                                seed.shamirThreshold,
                                seed.shamirTotal
                            )
                        } else {
                            stringResource(
                                R.string.setsc_seed_meta_slip39_unknown,
                                seed.shamirThreshold
                            )
                        }
                    } else {
                        "BIP-39 · "
                    }) + stringResource(R.string.setsc_seed_meta_suffix, seed.wordCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionHeader(
            stringResource(R.string.wallet_select_chain),
            subtitle = stringResource(R.string.setsc_chain_subtitle)
        )
        TextButton(onClick = { managingNetworks = true }) {
            Text(stringResource(R.string.setsc_network_visibility))
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Chain.derivableChains.forEach { option ->
                FilterChip(
                    selected = chain == option,
                    onClick = { chain = option },
                    label = { Text(option.displayName) }
                )
            }
        }

        if (accounts.isEmpty()) {
            preview?.let {
                SeedAccountCard(
                    entry = SeedAccountEntry(seed.id, chain, 0, it.address, ""),
                    path = it.path,
                    note = it.note,
                    previewOnly = true,
                    onQr = { qr = ctx.getString(R.string.setsc_qr_preview_address, chain.displayName) to it.address },
                    onRename = null,
                    onRemove = null
                )
                Text(
                    stringResource(R.string.setsc_no_addresses_yet),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            accounts.forEach { entry ->
                val path = vm.deriveSeedAccount(seed.id, chain, entry.index)?.path
                    ?: chain.defaultPath.orEmpty()
                SeedAccountCard(
                    entry = entry,
                    path = path,
                    note = null,
                    previewOnly = false,
                    onQr = { qr = ctx.getString(R.string.setsc_qr_address, entry.index, chain.displayName) to entry.address },
                    onRename = { renaming = entry },
                    onRemove = { removing = entry }
                )
            }
        }

        Button(
            onClick = {
                adding = true
                vm.addSeedAccount(seed.id, chain) {
                    adding = false
                }
            },
            enabled = !adding && !vm.busy,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Text(
                if (adding) stringResource(R.string.hub_deriving) else {
                    val next = accounts.maxOfOrNull { it.index }?.plus(1) ?: 0
                    stringResource(R.string.setsc_derive_new_address, next)
                }
            )
        }

        Text(
            stringResource(R.string.setsc_seed_footnote),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    qr?.let { (title, data) ->
        QrDataDialog(title = title, data = data, onDismiss = { qr = null }, allowCopy = true)
    }
    renaming?.let { entry ->
        RenameSeedAccountDialog(
            vm = vm,
            seed = seed,
            entry = entry,
            onDismiss = { renaming = null }
        )
    }
    removing?.let { entry ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.hub_delete_address)) },
            text = { Text(stringResource(R.string.hub_address_delete_confirm, entry.index)) },
            confirmButton = {
                TextButton(onClick = {
                    removingGate = entry
                    removing = null
                }) { Text(stringResource(R.string.wallet_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.wallet_cancel)) }
            }
        )
    }
    removingGate?.let { entry ->
        SensitiveActionGate(
            title = stringResource(R.string.hub_delete_address),
            vm = vm,
            action = SensitiveAction.DELETE_ADDRESS,
            onDismiss = { removingGate = null },
            onAuthorized = { grant ->
                if (grant != null) {
                    vm.removeSeedAccount(seed.id, entry.chain, entry.index, grant)
                }
                removingGate = null
            }
        )
    }
    if (managingNetworks) {
        NetworkVisibilityDialog(
            vm = vm,
            seed = seed,
            onDismiss = { managingNetworks = false }
        )
    }
}

@Composable
private fun NetworkVisibilityDialog(
    vm: ColdViewModel,
    seed: SeedRecord,
    onDismiss: () -> Unit
) {
    var hidden by remember(seed.id) { mutableStateOf(vm.hiddenNetworks(seed.id)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setsc_network_visibility_title)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.setsc_network_visibility_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NetworkCatalog.all.forEach { network ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = network.networkKey !in hidden,
                            onCheckedChange = { visible ->
                                hidden = if (visible) {
                                    hidden - network.networkKey
                                } else {
                                    hidden + network.networkKey
                                }
                            }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(network.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                network.symbol,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.updateHiddenNetworks(seed.id, hidden)
                onDismiss()
            }) { Text(stringResource(R.string.setsc_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.wallet_cancel)) }
        }
    )
}

@Composable
private fun SeedAccountCard(
    entry: SeedAccountEntry,
    path: String,
    note: String?,
    previewOnly: Boolean,
    onQr: () -> Unit,
    onRename: (() -> Unit)?,
    onRemove: (() -> Unit)?
) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (entry.label.isNotBlank()) entry.label
                    else stringResource(R.string.setsc_address_index, entry.index),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                StatusTag(
                    if (previewOnly) stringResource(R.string.hub_address_preview)
                    else stringResource(R.string.hub_address_saved),
                    container = MaterialTheme.colorScheme.surfaceVariant,
                    content = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                entry.address,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(R.string.setsc_path, path),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            note?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onQr, shape = MaterialTheme.shapes.medium) {
                    Text(stringResource(R.string.wallet_qr))
                }
                if (!previewOnly) {
                    onRename?.let {
                        OutlinedButton(onClick = it, shape = MaterialTheme.shapes.medium) {
                            Text(stringResource(R.string.wallet_rename))
                        }
                    }
                    onRemove?.let {
                        TextButton(onClick = it) {
                            Text(stringResource(R.string.wallet_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameSeedAccountDialog(
    vm: ColdViewModel,
    seed: SeedRecord,
    entry: SeedAccountEntry,
    onDismiss: () -> Unit
) {
    var label by remember(entry) { mutableStateOf(entry.label) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hub_rename_address, entry.index)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(64) },
                    label = { Text(stringResource(R.string.hub_address_label_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.renameSeedAccount(seed.id, entry.chain, entry.index, label)
                onDismiss()
            }) { Text(stringResource(R.string.setsc_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.wallet_cancel)) } }
    )
}

/** 导入私钥详情：链、地址、标签重命名与删除；Monero 提供官方 25 词备份。 */
@Composable
internal fun KeyDetailDialog(
    vm: ColdViewModel,
    entry: ImportedAccount,
    onDismiss: () -> Unit
) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteGate by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf(false) }
    var backupAuth by remember { mutableStateOf(false) }
    var backupPhrase by remember { mutableStateOf<String?>(null) }
    var viewKeyAuth by remember { mutableStateOf(false) }
    var viewKey by remember { mutableStateOf<String?>(null) }
    val isMonero = entry.account.chain == Chain.XMR

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(entry.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusTag(entry.account.chain.displayName)
                Text(
                    entry.account.address,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    stringResource(R.string.setsc_key_source_imported),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isMonero) {
                    Text(
                        stringResource(R.string.setsc_key_monero_export_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                // 操作纵向排列：窄屏下 5 个按钮并排会溢出，且删除紧邻关闭易误触。
                TextButton(
                    onClick = { renaming = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.wallet_rename)) }
                if (isMonero) {
                    TextButton(
                        onClick = { backupAuth = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.wallet_backup_words)) }
                    TextButton(
                        onClick = { viewKeyAuth = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.setsc_monero_viewkey)) }
                }
                TextButton(
                    onClick = { qr = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.wallet_qr)) }
                TextButton(
                    onClick = { deleting = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        stringResource(R.string.wallet_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.wallet_close)) }
        }
    )

    if (backupAuth) {
        SensitiveActionGate(
            title = stringResource(R.string.setsc_gate_monero_backup),
            vm = vm,
            action = SensitiveAction.EXPORT_PRIVATE_KEY,
            onDismiss = { backupAuth = false },
            onAuthorized = { grant ->
                if (grant != null) {
                    backupPhrase = runCatching {
                        vm.moneroBackupWords(entry.id, grant)?.joinToString(" ")
                    }.getOrNull()
                }
                backupAuth = false
            }
        )
    }
    backupPhrase?.let { phrase ->
        QrDataDialog(
            title = stringResource(R.string.setsc_monero_backup_title),
            data = phrase,
            onDismiss = { backupPhrase = null },
            warning = stringResource(R.string.setsc_monero_backup_warning)
        )
    }
    if (viewKeyAuth) {
        SensitiveActionGate(
            title = stringResource(R.string.setsc_gate_monero_viewkey),
            vm = vm,
            action = SensitiveAction.EXPORT_PRIVATE_KEY,
            onDismiss = { viewKeyAuth = false },
            onAuthorized = { grant ->
                if (grant != null) {
                    viewKey = vm.moneroViewKey(entry.id, grant)
                }
                viewKeyAuth = false
            }
        )
    }
    viewKey?.let { key ->
        QrDataDialog(
            title = stringResource(R.string.setsc_monero_viewkey_title),
            data = key,
            onDismiss = { viewKey = null },
            warning = stringResource(R.string.setsc_monero_viewkey_warning)
        )
    }
    if (renaming) {
        var label by remember { mutableStateOf(entry.label) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.setsc_rename_key)) },
            text = {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(64) },
                    label = { Text(stringResource(R.string.setsc_key_name_reset_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renamePrivateKey(entry.id, label) { renaming = false }
                }) { Text(stringResource(R.string.setsc_save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.wallet_cancel)) } }
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.setsc_delete_key_title)) },
            text = { Text(stringResource(R.string.setsc_delete_key_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    deleteGate = true
                }) { Text(stringResource(R.string.setsc_confirm_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.wallet_cancel)) } }
        )
    }
    if (deleteGate) {
        SensitiveActionGate(
            title = stringResource(R.string.setsc_delete_key_title),
            vm = vm,
            action = SensitiveAction.DELETE_PRIVATE_KEY,
            onDismiss = { deleteGate = false },
            onAuthorized = { grant ->
                if (grant != null) {
                    vm.deletePrivateKey(entry.id, grant)
                    onDismiss()
                }
                deleteGate = false
            }
        )
    }
    if (qr) {
        QrDataDialog(
            title = stringResource(R.string.setsc_qr_imported_address, entry.account.chain.displayName),
            data = entry.account.address,
            onDismiss = { qr = false }
        )
    }
}
