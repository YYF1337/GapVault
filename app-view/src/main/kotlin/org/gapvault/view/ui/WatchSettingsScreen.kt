package org.gapvault.view.ui

import org.gapvault.shared.ui.*

import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.core.chain.ImportedAccount
import org.gapvault.core.ur.TextUrDecoder
import org.gapvault.core.vault.BtcDerivation
import org.gapvault.core.watch.ExportedWallet
import org.gapvault.core.watch.ExportBundle
import org.gapvault.core.watch.WatchExport
import org.gapvault.core.network.NetworkCatalog
import org.gapvault.core.network.NetworkDescriptor
import org.gapvault.view.R
import org.gapvault.view.WatchViewModel
import androidx.compose.ui.platform.LocalClipboardManager
import org.gapvault.view.dapp.AccountChainRpcSupport
import org.gapvault.view.dapp.CosmosRpc
import org.gapvault.view.dapp.EvmRpc
import org.gapvault.view.dapp.SolanaRpc
import org.gapvault.view.dapp.TonRpc
import org.gapvault.view.dapp.TronRpc
import org.gapvault.view.dapp.UtxoRpc
import org.gapvault.view.dapp.XrpRpc
import org.gapvault.view.watch.WatchToken
import org.gapvault.view.watch.WatchTx
import org.gapvault.view.watch.WatchWalletConfig
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
@Composable
internal fun WatchSettings(vm: WatchViewModel) {
    var url by remember(vm.esploraUrl) { mutableStateOf(vm.esploraUrl) }
    var evmUrl by remember(vm.evmRpc) { mutableStateOf(vm.evmRpc) }
    var tronUrl by remember(vm.tronApi) { mutableStateOf(vm.tronApi) }
    var tronKey by remember(vm.tronApiKey) { mutableStateOf(vm.tronApiKey) }
    var solanaUrl by remember(vm.solanaRpc) { mutableStateOf(vm.solanaRpc) }
    var cosmosUrl by remember(vm.cosmosRest) { mutableStateOf(vm.cosmosRest) }
    var xrpUrl by remember(vm.xrpRpc) { mutableStateOf(vm.xrpRpc) }
    var tonUrl by remember(vm.tonApi) { mutableStateOf(vm.tonApi) }
    var moneroUrl by remember(vm.moneroLwsUrl) { mutableStateOf(vm.moneroLwsUrl) }
    var moneroNode by remember(vm.moneroNodeUrl) { mutableStateOf(vm.moneroNodeUrl) }
    val moneroHttpsError = stringResource(R.string.wvm_monero_lws_https)
    var wcProjectId by remember(vm.walletConnectProjectId) { mutableStateOf(vm.walletConnectProjectId) }
    var deleting by remember { mutableStateOf<WatchWalletConfig?>(null) }
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var addingAddress by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<ExportBundle?>(null) }
    var accountQr by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renamingAccount by remember { mutableStateOf<ImportedAccount?>(null) }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SectionHeader(stringResource(R.string.watch_network_nodes), subtitle = stringResource(R.string.watch_nodes_subtitle))
        GvCard {
            Text("Bitcoin · Esplora", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Esplora API") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GvChip(
                    text = "Blockstream",
                    selected = url.startsWith("https://blockstream.info"),
                    onClick = { url = "https://blockstream.info/api" }
                )
                GvChip(
                    text = "mempool.space",
                    selected = url.startsWith("https://mempool.space"),
                    onClick = { url = "https://mempool.space/api" }
                )
            }
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_save_node),
                onClick = { vm.updateEsplora(url) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        GvCard {
            Text("EVM JSON-RPC", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.watch_evm_node_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = evmUrl,
                onValueChange = { evmUrl = it },
                label = { Text(stringResource(R.string.watch_evm_rpc_optional)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_save_evm_node),
                onClick = { vm.updateEvmRpc(evmUrl) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        GvCard {
            Text("TRON · TronGrid", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = tronUrl,
                onValueChange = { tronUrl = it },
                label = { Text("TRON API") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = tronKey,
                onValueChange = { tronKey = it },
                label = { Text(stringResource(R.string.watch_tron_api_key)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_save_tron_node),
                onClick = {
                    vm.updateTronApi(tronUrl)
                    vm.updateTronApiKey(tronKey)
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        GvCard {
            Text("Solana JSON-RPC", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = solanaUrl,
                onValueChange = { solanaUrl = it },
                label = { Text("Solana RPC") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_save_solana_node),
                onClick = { vm.updateSolanaRpc(solanaUrl) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        GvCard {
            Text("Cosmos REST", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = cosmosUrl,
                onValueChange = { cosmosUrl = it },
                label = { Text("Cosmos LCD") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GvChip(
                    text = "publicnode",
                    selected = cosmosUrl.contains("cosmos-rest.publicnode.com"),
                    onClick = { cosmosUrl = "https://cosmos-rest.publicnode.com" }
                )
                GvChip(
                    text = "Lava",
                    selected = cosmosUrl.contains("lava.build"),
                    onClick = { cosmosUrl = "https://cosmos.lava.build" }
                )
            }
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_save_cosmos_node),
                onClick = { vm.updateCosmosRest(cosmosUrl) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        GvCard {
            Text("XRP Ledger JSON-RPC", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = xrpUrl,
                onValueChange = { xrpUrl = it },
                label = { Text("XRP RPC") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GvChip(
                    text = "xrplcluster",
                    selected = xrpUrl.contains("xrplcluster.com"),
                    onClick = { xrpUrl = "https://xrplcluster.com" }
                )
                GvChip(
                    text = "Ripple s1",
                    selected = xrpUrl.contains("s1.ripple.com"),
                    onClick = { xrpUrl = "https://s1.ripple.com:51234" }
                )
            }
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_save_xrp_node),
                onClick = { vm.updateXrpRpc(xrpUrl) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        GvCard {
            Text("TON HTTP API", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = tonUrl,
                onValueChange = { tonUrl = it },
                label = { Text("toncenter v2") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GvChip(
                    text = "toncenter",
                    selected = tonUrl.contains("toncenter.com"),
                    onClick = { tonUrl = "https://toncenter.com/api/v2" }
                )
                GvChip(
                    text = "tonapi.io",
                    selected = tonUrl.contains("tonapi.io"),
                    onClick = { tonUrl = "https://tonapi.io" }
                )
            }
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_save_ton_node),
                onClick = { vm.updateTonApi(tonUrl) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        GvCard {
            Text(
                stringResource(R.string.watch_monero_lws_title),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.watch_monero_lws_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = moneroUrl,
                onValueChange = { moneroUrl = it },
                label = { Text("monero-lws") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GvPrimaryButton(
                    text = stringResource(R.string.watch_monero_save_lws),
                    onClick = { vm.updateMoneroLws(moneroUrl) },
                    modifier = Modifier.weight(1f)
                )
                GvSecondaryButton(
                    text = stringResource(R.string.watch_monero_test_lws),
                    onClick = {
                        if (!moneroUrl.trim().startsWith("https://")) {
                            vm.showMessage(moneroHttpsError)
                        } else {
                            vm.testMoneroLws(moneroUrl)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        GvCard {
            Text(
                stringResource(R.string.watch_monero_node_title),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.watch_monero_node_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = moneroNode,
                onValueChange = { moneroNode = it },
                label = { Text("monerod") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_monero_node_save),
                onClick = { vm.updateMoneroNode(moneroNode) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        SectionHeader(stringResource(R.string.watch_section_connect))
        GvCard {
            Text("WalletConnect v2", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.watch_wc_project_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = wcProjectId,
                onValueChange = { wcProjectId = it },
                label = { Text(stringResource(R.string.watch_wc_project_id)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_save_wc_project),
                onClick = { vm.updateWalletConnectProjectId(wcProjectId) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        SectionHeader(stringResource(R.string.watch_chain_accounts), subtitle = stringResource(R.string.watch_chain_accounts_subtitle))
        if (vm.allChainAccounts.isEmpty()) {
            EmptyHint(stringResource(R.string.watch_no_chain_accounts))
        }
        vm.standaloneAccounts.forEach { entry ->
            GvCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "${entry.account.chain.displayName} · ${entry.label}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        MonoText(entry.account.address)
                    }
                    IconButton(onClick = { renamingAccount = entry }) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.watch_rename_address)
                        )
                    }
                    IconButton(
                        onClick = {
                            accountQr = entry.account.address to
                                (entry.account.chain.displayName + " · " + entry.label)
                        }
                    ) {
                        Icon(
                            Icons.Outlined.QrCode2,
                            contentDescription = stringResource(R.string.watch_qr_code)
                        )
                    }
                    IconButton(onClick = { vm.removeStandaloneAccount(entry.id) }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.watch_delete_chain_account),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        SectionHeader(
            stringResource(R.string.watch_watch_wallet),
            subtitle = stringResource(R.string.watch_wallets_subtitle),
            action = { StatusTag("${vm.wallets.size}") }
        )
        if (vm.wallets.isEmpty()) {
            EmptyHint(stringResource(R.string.watch_no_wallets))
        }
        vm.wallets.forEach { wallet ->
            GvCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(wallet.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            when {
                                wallet.isAddressOnly ->
                                    "${stringResource(R.string.watch_address_only_tag)} · " +
                                        wallet.network.displayName(LocalContext.current)
                                wallet.isSingleSig ->
                                    "${stringResource(R.string.watch_single_sig_tag)} · " +
                                        "${wallet.addressType?.name.orEmpty()} · " +
                                        wallet.network.displayName(LocalContext.current)
                                else ->
                                    "${wallet.threshold}-of-${wallet.publicKeys.size} · " +
                                        "${wallet.scriptType.displayName(LocalContext.current)} · " +
                                        BtcDerivation.accountPath(BtcNetwork.MAINNET, wallet.scriptType)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { deleting = wallet }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.watch_delete_watch_wallet),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
        GvPrimaryButton(
            text = stringResource(R.string.watch_import_cold_wallet),
            onClick = { importing = true },
            icon = Icons.Outlined.QrCode2,
            modifier = Modifier.fillMaxWidth()
        )
        GvSecondaryButton(
            text = stringResource(R.string.watch_manual_add),
            onClick = { addingAddress = true },
            icon = Icons.Outlined.Add,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            "GapVault View 0.1.0 · Apache-2.0",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }

    accountQr?.let { (address, title) ->
        QrDataDialog(
            title = title,
            data = address,
            onDismiss = { accountQr = null },
            allowCopy = true
        )
    }

    renamingAccount?.let { entry ->
        var label by remember(entry.id) { mutableStateOf(entry.label) }
        AlertDialog(
            onDismissRequest = { renamingAccount = null },
            title = { Text(stringResource(R.string.watch_rename_address)) },
            text = {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(40) },
                    label = { Text(stringResource(R.string.watch_wallet_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.renameStandaloneAccount(entry.id, label)
                        renamingAccount = null
                    }
                ) { Text(stringResource(R.string.watch_rename_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renamingAccount = null }) {
                    Text(stringResource(R.string.watch_cancel))
                }
            }
        )
    }

    deleting?.let { wallet ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.watch_delete_watch_wallet)) },
            text = {
                Text(stringResource(R.string.watch_delete_wallet_msg, wallet.label))
            },
            confirmButton = {
                Button(onClick = {
                    vm.deleteWallet(wallet.id)
                    deleting = null
                }) { Text(stringResource(R.string.watch_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.watch_cancel)) }
            }
        )
    }
    if (creating) {
        CreateWalletDialog(vm) { creating = false }
    }
    if (importing) {
        ImportWalletDialog(
            onDismiss = { importing = false },
            onDecoded = {
                importing = false
                imported = it
            }
        )
    }
    if (addingAddress) {
        ManualAddressDialog(
            vm = vm,
            onCreateMultisig = { creating = true },
            onDismiss = { addingAddress = false }
        )
    }
    imported?.let { entries ->
        ImportNamesDialog(vm, entries, onDismiss = { imported = null })
    }
}

/** 粘贴 GVW1 文本或扫码导入冷端钱包。 */
@Composable
internal fun ImportWalletDialog(
    onDismiss: () -> Unit,
    onDecoded: (ExportBundle) -> Unit
) {
    val decoder = remember { TextUrDecoder() }
    val delivered = remember { AtomicBoolean(false) }
    var text by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    val pasteRequired = stringResource(R.string.watch_paste_required)

    fun handlePayload(payload: String) {
        runCatching { WatchExport.decodeBundle(payload) }
            .onSuccess {
                if (delivered.compareAndSet(false, true)) onDecoded(it)
            }
            .onFailure {
                error = it.message
                delivered.set(false)
            }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.watch_import_wallet_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (scanning) {
                    QrScanner { raw ->
                        if (delivered.get()) return@QrScanner
                        val value = raw.trim()
                        val payload = when {
                            value.startsWith("UR:", ignoreCase = true) -> runCatching {
                                decoder.receive(value)?.also { progress = decoder.progress.toFloat() }
                            }.getOrNull()
                            value.startsWith("GVW1") -> {
                                progress = 1f
                                value
                            }
                            else -> null
                        }
                        if (payload != null) handlePayload(payload)
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    OutlinedTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            error = null
                        },
                        label = { Text(stringResource(R.string.watch_import_paste_label)) },
                        placeholder = { Text(stringResource(R.string.watch_import_paste_hint)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                TextButton(onClick = { scanning = !scanning; error = null }) {
                    Text(
                        if (scanning) {
                            stringResource(R.string.watch_import_paste_label)
                        } else {
                            stringResource(R.string.watch_scan_import)
                        }
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !scanning,
                onClick = {
                    val value = text.trim()
                    if (value.isEmpty()) {
                        error = pasteRequired
                        return@Button
                    }
                    handlePayload(value)
                }
            ) { Text(stringResource(R.string.watch_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.watch_cancel)) } }
    )
}

/** 选择网络后手动添加观察地址；BTC 地址建立独立观察钱包，其余链加入链账户。 */
@Composable
internal fun ManualAddressDialog(
    vm: WatchViewModel,
    onCreateMultisig: () -> Unit,
    onDismiss: () -> Unit,
    initialNetwork: NetworkDescriptor? = null
) {
    val networks = NetworkCatalog.all
    var network by remember(initialNetwork) {
        mutableStateOf(
            initialNetwork?.let { base -> networks.firstOrNull { it.networkKey == base.networkKey } }
                ?: networks.first()
        )
    }
    var expanded by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val addressRequired = stringResource(R.string.watch_paste_required)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.watch_manual_add_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        NetworkIcon(network, networkIconRes(network), size = 20.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${network.displayName} (${network.symbol})",
                            modifier = Modifier.weight(1f)
                        )
                        Text("▾")
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier.heightIn(max = 420.dp)
                    ) {
                        networks.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        NetworkIcon(item, networkIconRes(item), size = 20.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            "${item.displayName} (${item.symbol})" +
                                                if (item.chain in watchBalanceChains) "" else
                                                    " · " + stringResource(R.string.watch_chain_address_only)
                                        )
                                    }
                                },
                                onClick = {
                                    network = item
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                if (network.chain !in watchBalanceChains) {
                    Text(
                        stringResource(
                            R.string.watch_chain_address_only_hint,
                            network.displayName
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                QrInputField(
                    value = address,
                    onValueChange = {
                        address = it
                        error = null
                    },
                    label = stringResource(R.string.watch_address_label),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.watch_wallet_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.watch_manual_address_hint, network.displayName),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                (error ?: vm.message)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                // 多签观察钱包仅 BTC 支持；其余网络只添加单个观察地址。
                if (network.chain == Chain.BTC) {
                    TextButton(
                        onClick = {
                            onDismiss()
                            onCreateMultisig()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.watch_create_watch_wallet))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (address.isBlank()) {
                        error = addressRequired
                        return@Button
                    }
                    vm.addWatchedAddress(network.chain, address, label) { ok ->
                        if (ok) onDismiss()
                    }
                }
            ) { Text(stringResource(R.string.watch_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.watch_cancel)) } }
    )
}

/** 导入名称确认；冷端名称已预填，可修改。 */
@Composable
internal fun ImportNamesDialog(
    vm: WatchViewModel,
    bundle: ExportBundle,
    onDismiss: () -> Unit
) {
    val wallets = bundle.wallets
    var names by remember { mutableStateOf(wallets.map { it.label }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (wallets.isEmpty() && bundle.singleSigWallets.isEmpty()) {
                    stringResource(R.string.watch_import_accounts_title, bundle.accounts.size)
                } else {
                    stringResource(
                        R.string.watch_import_wallets_title,
                        wallets.size + bundle.singleSigWallets.size
                    )
                }
            )
        },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                wallets.forEachIndexed { index, wallet ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${wallet.threshold}-of-${wallet.publicKeys.size} · " +
                                "${wallet.scriptType.displayName(LocalContext.current)} · " +
                                BtcDerivation.accountPath(BtcNetwork.MAINNET, wallet.scriptType),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (wallet.accounts.isNotEmpty()) {
                            Text(
                                wallet.accounts.joinToString(" · ") {
                                    "${it.chain.displayName} ${it.address.take(12)}…"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedTextField(
                            value = names[index],
                            onValueChange = { value ->
                                names = names.toMutableList().also { it[index] = value }
                            },
                            label = { Text(stringResource(R.string.watch_wallet_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (bundle.accounts.isNotEmpty()) {
                    Text(
                        stringResource(
                            R.string.watch_standalone_accounts,
                            bundle.accounts.size,
                            bundle.accounts.joinToString(stringResource(R.string.watch_list_separator)) {
                                "${it.account.chain.displayName} ${it.label}"
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                vm.importBundle(bundle, names) { ok ->
                    if (ok) onDismiss()
                }
            }) { Text(stringResource(R.string.watch_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.watch_cancel)) } }
    )
}

@Composable
internal fun CreateWalletDialog(vm: WatchViewModel, onDismiss: () -> Unit) {
    var label by remember { mutableStateOf("") }
    var scriptType by remember { mutableStateOf(ScriptType.P2WSH) }
    var threshold by remember { mutableStateOf("2") }
    var keys by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.watch_new_wallet)) },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QrInputField(
                    value = label,
                    onValueChange = { label = it },
                    label = stringResource(R.string.watch_wallet_name),
                    showQr = false,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(stringResource(R.string.watch_addr_derivation), style = MaterialTheme.typography.labelMedium)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScriptType.values().forEach { option ->
                        GvChip(
                            text = "${option.displayName(LocalContext.current)} · " +
                                BtcDerivation.accountPath(BtcNetwork.MAINNET, option),
                            selected = scriptType == option,
                            onClick = { scriptType = option },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                OutlinedTextField(
                    value = threshold,
                    onValueChange = { threshold = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.watch_threshold)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                QrInputField(
                    value = keys,
                    onValueChange = { keys = it },
                    label = stringResource(R.string.watch_cosigner_keys),
                    singleLine = false,
                    minLines = 3,
                    appendOnScan = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.watch_keys_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                vm.message?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    vm.createWallet(
                        label = label,
                        scriptType = scriptType,
                        threshold = threshold.toIntOrNull() ?: 0,
                        keysText = keys
                    ) { ok -> if (ok) onDismiss() }
                }
            ) { Text(stringResource(R.string.watch_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.watch_cancel)) }
        }
    )
}
