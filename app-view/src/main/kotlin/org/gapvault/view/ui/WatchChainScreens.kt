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
import androidx.compose.material.icons.outlined.Check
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import org.gapvault.core.monero.MoneroNative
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
internal fun ChainAccountPanel(vm: WatchViewModel) {
    val network = vm.selectedNetwork
    val chain = network.chain
    val focused = vm.focusedAccount
    val accounts = vm.accountsFor(network).filter { entry ->
        focused == null || entry.second.address == focused.address
    }
    var showForward by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var addingToken by remember { mutableStateOf(false) }

    LaunchedEffect(network.networkKey, focused?.address) { vm.loadChain(chain) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            network.displayName,
            subtitle = chain.defaultPath ?: stringResource(R.string.watch_import_account),
            action = {
                IconButton(onClick = { vm.loadChain(chain) }, enabled = !vm.chainLoading) {
                    Icon(Icons.Outlined.Sync, contentDescription = stringResource(R.string.watch_refresh))
                }
            }
        )
        if (accounts.isEmpty()) {
            EmptyHint(stringResource(R.string.watch_chain_not_exported, chain.displayName))
        }
        accounts.forEach { (label, account) ->
            ChainAccountCard(label, account)
        }

        if (chain == Chain.EVM || chain == Chain.TRON || chain == Chain.SOLANA ||
            chain == Chain.COSMOS || chain == Chain.XRP || chain == Chain.TON ||
            chain == Chain.LTC || chain == Chain.DOGE || chain == Chain.BCH ||
            chain == Chain.ZEC
        ) {
            ChainBalanceCard(vm, network)
            if (chain == Chain.TON) {
                TonNftSection(vm)
            }
            if (chain == Chain.ZEC) {
                GvBanner(stringResource(R.string.watch_zec_transparent_only))
            }
            if (chain == Chain.EVM || chain == Chain.TRON) {
                ChainSendCard(vm, chain, network.symbol) { addingToken = true }
            } else {
                NativeTransferCard(vm, chain)
            }
            // 高级操作默认收起，避免链账户页信息过载。
            if (chain == Chain.TRON || chain == Chain.COSMOS || chain == Chain.SOLANA ||
                chain == Chain.TON || chain == Chain.XRP
            ) {
                GvSecondaryButton(
                    text = if (vm.showAdvancedActions) {
                        stringResource(R.string.watch_hide_advanced)
                    } else {
                        stringResource(R.string.watch_advanced_actions)
                    },
                    onClick = { vm.showAdvancedActions = !vm.showAdvancedActions },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (vm.showAdvancedActions) {
                if (chain == Chain.TRON) {
                    TronActionsCard(vm)
                }
                if (chain == Chain.COSMOS) {
                    CosmosActionsCard(vm)
                }
                if (chain == Chain.SOLANA) {
                    SolanaActionsCard(vm)
                }
                if (chain == Chain.TON) {
                    TonActionsCard(vm)
                }
                if (chain == Chain.XRP) {
                    XrpActionsCard(vm)
                }
            }

            if (vm.forwarding != null) {
                GvCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.watch_awaiting_cold_sign),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        StatusTag(
                            stringResource(R.string.watch_pending_sign),
                            container = MaterialTheme.colorScheme.tertiaryContainer,
                            content = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.watch_forward_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GvPrimaryButton(
                            text = stringResource(R.string.watch_request_qr),
                            onClick = { showForward = true },
                            icon = Icons.Outlined.QrCode2,
                            modifier = Modifier.weight(1f)
                        )
                        GvSecondaryButton(
                            text = stringResource(R.string.watch_fetch_signature),
                            onClick = { scanning = true },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (chain == Chain.EVM || chain == Chain.TRON) {
                SectionHeader(
                    stringResource(R.string.watch_tokens),
                    action = { TextButton(onClick = { addingToken = true }) { Text(stringResource(R.string.watch_add)) } }
                )
            }
            vm.tokens.filter { it.chainId == chain.id && (chain == Chain.EVM || chain == Chain.TRON) }
                .forEach { token ->
                GvCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val tokenRaw = if (chain == Chain.EVM) {
                            vm.evmTokenBalances[token.contract] ?: java.math.BigInteger.ZERO
                        } else {
                            vm.tronTokenBalances[token.contract] ?: java.math.BigInteger.ZERO
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(token.symbol, style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(
                                    R.string.watch_balance_value,
                                    EvmRpc.formatUnits(tokenRaw, token.decimals)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            vm.tokenUsdtValue(token, tokenRaw)?.let { usdt ->
                                Text(
                                    stringResource(R.string.watch_usdt_estimate, usdt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = { vm.removeToken(token) }) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.watch_delete_token),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            if ((chain == Chain.EVM || chain == Chain.TRON) &&
                vm.tokens.none {
                    it.chainId == chain.id &&
                        (chain != Chain.EVM || it.network == network.networkKey)
                }
            ) {
                EmptyHint(stringResource(R.string.watch_no_tokens))
            }
        } else if (chain in AccountChainRpcSupport.chains) {
            // 只读账户链：展示链上余额与 USDT 换算，不提供转账入口。
            ChainBalanceCard(vm, network)
            GvBanner(stringResource(R.string.watch_readonly_banner, chain.displayName))
        } else if (chain == Chain.XMR) {
            MoneroWatchCard(vm)
        } else {
            GvBanner(stringResource(R.string.watch_readonly_banner, chain.displayName))
        }

        val records = vm.txRecords.filter { it.chain == chain.id }
        if (records.isNotEmpty()) {
            SectionHeader(stringResource(R.string.watch_tx_records), subtitle = stringResource(R.string.watch_records_subtitle))
            records.forEach { record ->
                GvCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            record.amount,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        StatusTag(record.status)
                    }
                    Spacer(Modifier.height(2.dp))
                    MonoText(record.hash)
                }
            }
        }
    }

    if (showForward) {
        val payload = vm.forwarding
        if (payload != null) {
            AlertDialog(
                onDismissRequest = { showForward = false },
                title = { Text(stringResource(R.string.watch_cold_sign_request)) },
                text = { AnimatedQr(payload) },
                confirmButton = {
                    TextButton(onClick = { showForward = false }) { Text(stringResource(R.string.watch_close)) }
                }
            )
        }
    }
    if (scanning) {
        AlertDialog(
            onDismissRequest = { scanning = false },
            title = { Text(stringResource(R.string.watch_scan_cold_signature)) },
            text = {
                QrScanner { raw ->
                    vm.importDappSignature(raw) { ok ->
                        if (ok) {
                            scanning = false
                            showForward = false
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { scanning = false }) { Text(stringResource(R.string.watch_cancel)) } }
        )
    }
    if (addingToken) {
        AddTokenDialog(vm, chain) { addingToken = false }
    }
}

@Composable
internal fun ChainAccountCard(
    label: String,
    account: ChainAccount,
    network: NetworkDescriptor? = null,
    onClick: (() -> Unit)? = null
) {
    var showQr by remember { mutableStateOf(false) }
    // EVM 家族一条账户对应多个网络：在具体网络页内按该网络显示名称与图标。
    val onNetwork = network?.takeIf { it.chain == account.chain }
    val displayLabel = onNetwork?.let { net ->
        val chainName = account.chain.displayName
        when {
            chainName.isNotEmpty() && label.contains(chainName) ->
                label.replace(chainName, net.displayName)
            // 裸链名 / 链 ID（如 "EVM"）也直接换成具体网络名。
            label == account.chain.id || label == chainName -> net.displayName
            else -> label
        }
    } ?: label
    val qrTitle = onNetwork?.let {
        stringResource(R.string.watch_chain_address, it.displayName)
    } ?: stringResource(R.string.watch_chain_address, account.chain.displayName)
    GvCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onNetwork != null) {
                        NetworkIcon(onNetwork, networkIconRes(onNetwork), size = 20.dp)
                    } else {
                        ChainIcon(account.chain, chainIconRes(account.chain), size = 20.dp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(displayLabel, style = MaterialTheme.typography.titleSmall)
                }
                MonoText(account.address, maxLines = 2)
                Text(
                    account.path,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val note = account.note ?: when (account.chain) {
                    Chain.CARDANO -> stringResource(R.string.watch_cardano_note)
                    Chain.SUBSTRATE -> stringResource(R.string.watch_substrate_note)
                    else -> null
                }
                note?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            IconButton(onClick = { showQr = true }) {
                Icon(
                    Icons.Outlined.QrCode2,
                    contentDescription = stringResource(R.string.watch_address_qr),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
    if (showQr) {
        QrImageDialog(qrTitle, account.address) { showQr = false }
    }
}

@Composable
internal fun ChainBalanceCard(
    vm: WatchViewModel,
    network: NetworkDescriptor,
    showTotal: Boolean = false
) {
    val chain = network.chain
    val loading = if (showTotal) vm.isNetworkTotalLoading(network) else vm.chainLoading
    val raw = vm.networkBalance(network, showTotal)
    val main = if (raw == null) stringResource(R.string.watch_not_synced) else when (chain) {
        Chain.EVM -> EvmRpc.formatUnits(raw, 18) + " " + network.symbol
        Chain.TRON -> TronRpc.formatSun(raw) + " TRX"
        Chain.SOLANA -> SolanaRpc.formatUnits(raw, 9) + " SOL"
        Chain.COSMOS -> CosmosRpc.formatUnits(raw, 6) + " ATOM"
        Chain.XRP -> XrpRpc.formatUnits(raw, 6) + " XRP"
        Chain.TON -> TonRpc.formatUnits(raw, 9) + " TON"
        Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC ->
            EvmRpc.formatUnits(raw, 8) + " " + chain.symbol
        in AccountChainRpcSupport.chains ->
            SolanaRpc.formatUnits(
                raw,
                AccountChainRpcSupport.decimals(chain)
            ) + " " + chain.symbol
        else -> ""
    }
    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    if (showTotal) {
                        R.string.watch_total_onchain_balance
                    } else {
                        R.string.watch_onchain_balance
                    }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            StatusTag(network.symbol)
            IconButton(
                onClick = {
                    if (showTotal) vm.loadNetworkTotal(network) else vm.loadChain(chain)
                    vm.refreshPrices()
                },
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.watch_refresh),
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (loading) stringResource(R.string.watch_querying) else main,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!loading) {
            if (showTotal && vm.networkFailedCount(network) > 0) {
                GvBanner(stringResource(R.string.wvm_balance_partial, vm.networkFailedCount(network)))
            }
            vm.networkUsdtValue(network, showTotal)?.let { usdt ->
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.watch_usdt_estimate, usdt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            vm.endpointFor(chain),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MoneroWatchCard(vm: WatchViewModel) {
    val keyVersion = vm.moneroKeyVersion
    val address = vm.accountFor(Chain.XMR)?.address
    val hasKey = remember(keyVersion, address) { vm.hasMoneroViewKey() }
    var viewKey by remember(address) { mutableStateOf("") }

    if (!hasKey) {
        GvCard {
            Text(
                stringResource(R.string.watch_monero_watch_title),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.watch_monero_watch_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            QrInputField(
                value = viewKey,
                onValueChange = { viewKey = it.trim() },
                label = stringResource(R.string.watch_monero_viewkey_label),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.watch_monero_privacy_notice, vm.moneroLwsUrl),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_monero_enable),
                enabled = viewKey.length >= 64,
                onClick = {
                    vm.importMoneroViewKey(viewKey) { ok -> if (ok) viewKey = "" }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        return
    }

    val info = vm.moneroInfo
    var infoOpen by remember { mutableStateOf(false) }
    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.watch_monero_available),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                stringResource(R.string.watch_monero_watchonly_tag),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(6.dp))
            StatusTag("XMR")
            IconButton(
                onClick = { infoOpen = true },
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.watch_monero_info_title),
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    vm.refreshMonero()
                    vm.refreshPrices()
                },
                enabled = !vm.moneroLoading,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.watch_refresh),
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                vm.moneroLoading -> stringResource(R.string.watch_querying)
                info == null -> "—"
                else -> SolanaRpc.formatUnits(info.balance, 12) + " XMR"
            },
            style = MaterialTheme.typography.headlineSmall
        )
        vm.usdtValue(Chain.XMR)?.let { usdt ->
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.watch_usdt_estimate, usdt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.watch_monero_cold_sign_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        info?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.watch_monero_received) + ": " +
                    SolanaRpc.formatUnits(it.totalReceived, 12),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.watch_monero_sent) + ": " +
                    SolanaRpc.formatUnits(it.totalSent, 12),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (it.lockedFunds > java.math.BigInteger.ZERO) {
                Text(
                    stringResource(R.string.watch_monero_locked) + ": " +
                        SolanaRpc.formatUnits(it.lockedFunds, 12),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                stringResource(
                    R.string.watch_monero_height,
                    it.scannedHeight.toString(),
                    it.blockchainHeight.toString()
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (it.blockchainHeight > 0 && it.scannedHeight < it.blockchainHeight) {
                val percent = (it.scannedHeight * 100 / it.blockchainHeight).toInt().coerceIn(0, 100)
                Text(
                    stringResource(R.string.watch_monero_syncing, percent),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.watch_monero_estimate_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (vm.moneroUpdatedAt > 0) {
                stringResource(
                    R.string.watch_monero_updated_at,
                    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(vm.moneroUpdatedAt))
                )
            } else {
                stringResource(R.string.watch_monero_never_updated)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        vm.moneroError?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.watch_monero_stale),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            vm.moneroLwsUrl,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(8.dp))
        GvSecondaryButton(
            text = stringResource(R.string.watch_monero_remove),
            onClick = vm::removeMoneroViewKey,
            modifier = Modifier.fillMaxWidth(),
            danger = true
        )
    }

    MoneroOfflineSignCard(vm)

    if (vm.moneroTxs.isNotEmpty()) {
        SectionHeader(stringResource(R.string.watch_monero_history))
        vm.moneroTxs.take(20).forEach { tx ->
            GvCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (tx.mempool) stringResource(R.string.watch_pending_confirmation)
                            else "#" + tx.height,
                            style = MaterialTheme.typography.titleSmall
                        )
                        MonoText(tx.hash)
                        if (!tx.mempool && tx.timestamp > 0) {
                            Text(
                                formatEpochTime(tx.timestamp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    val incoming = tx.totalReceived > java.math.BigInteger.ZERO
                    Text(
                        (if (incoming) "+" else "-") + SolanaRpc.formatUnits(
                            if (incoming) tx.totalReceived else tx.totalSent,
                            12
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (incoming) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    } else if (!vm.moneroLoading && info != null) {
        EmptyHint(stringResource(R.string.watch_monero_no_txs))
    }

    if (infoOpen) {
        AlertDialog(
            onDismissRequest = { infoOpen = false },
            title = { Text(stringResource(R.string.watch_monero_info_title)) },
            text = { Text(stringResource(R.string.watch_monero_info_body)) },
            confirmButton = {
                TextButton(onClick = { infoOpen = false }) {
                    Text(stringResource(R.string.watch_monero_info_close))
                }
            }
        )
    }
}

@Composable
private fun MoneroOfflineSignCard(vm: WatchViewModel) {
    if (!MoneroNative.isAvailable()) return
    var restoreHeight by remember { mutableStateOf(vm.moneroRestoreHeight().toString()) }
    var destination by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }

    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.watch_monero_offline_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            StatusTag("wallet2")
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.watch_monero_offline_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = restoreHeight,
            onValueChange = { restoreHeight = it.filter(Char::isDigit) },
            label = { Text(stringResource(R.string.watch_monero_restore_height)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvPrimaryButton(
                text = if (vm.moneroSyncing) {
                    stringResource(R.string.watch_querying)
                } else {
                    stringResource(R.string.watch_monero_sync)
                },
                onClick = { vm.syncMoneroWallet(restoreHeight.toLongOrNull() ?: 0L) },
                enabled = !vm.moneroSyncing,
                modifier = Modifier.weight(1f)
            )
            if (vm.moneroSyncHeight > 0) {
                Text(
                    stringResource(R.string.watch_monero_synced_height, vm.moneroSyncHeight),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = destination,
            onValueChange = { destination = it.trim() },
            label = { Text(stringResource(R.string.watch_monero_destination)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = amount,
            onValueChange = { amount = it.trim() },
            label = { Text(stringResource(R.string.watch_monero_amount)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        GvPrimaryButton(
            text = if (vm.moneroBuilding) {
                stringResource(R.string.watch_querying)
            } else {
                stringResource(R.string.watch_monero_build)
            },
            onClick = { vm.buildMoneroUnsigned(destination, amount) },
            enabled = !vm.moneroBuilding && !vm.moneroSyncing &&
                destination.isNotBlank() && amount.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        )
        vm.moneroSendError?.let {
            Spacer(Modifier.height(6.dp))
            GvBanner(it, error = true)
        }
        vm.moneroUnsignedQr?.let { payload ->
            Spacer(Modifier.height(10.dp))
            GvDivider()
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.watch_monero_unsigned_ready),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            AnimatedQr(payload)
            Spacer(Modifier.height(6.dp))
            Text(
                vm.moneroNodeUrl,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        GvSecondaryButton(
            text = stringResource(R.string.watch_monero_scan_signed),
            onClick = { scanning = true },
            enabled = !vm.moneroBroadcasting,
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (scanning) {
        val decoder = remember { TextUrDecoder() }
        AlertDialog(
            onDismissRequest = { scanning = false },
            title = { Text(stringResource(R.string.watch_monero_scan_signed)) },
            text = {
                QrScanner { raw ->
                    val text = raw.trim()
                    if (text.startsWith("UR:", ignoreCase = true)) {
                        val payload = runCatching { decoder.receive(text) }.getOrNull()
                        if (payload != null) {
                            scanning = false
                            vm.broadcastMoneroSigned(payload)
                        }
                    } else if (text.startsWith("GVM2")) {
                        scanning = false
                        vm.broadcastMoneroSigned(text)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { scanning = false }) {
                    Text(stringResource(R.string.watch_cancel))
                }
            }
        )
    }
}

@Composable
private fun ChainSendCard(
    vm: WatchViewModel,
    chain: Chain,
    symbol: String,
    onAddToken: () -> Unit
) {
    var kind by remember(chain) { mutableStateOf("native") }
    var to by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var contract by remember { mutableStateOf("") }
    var decimals by remember { mutableStateOf("18") }
    var selectedToken by remember { mutableStateOf<WatchToken?>(null) }
    val addressInvalid = to.isNotBlank() && !when (chain) {
        Chain.EVM -> to.matches(Regex("0x[0-9a-fA-F]{40}"))
        Chain.TRON -> to.matches(Regex("T[1-9A-HJ-NP-Za-km-z]{33}"))
        else -> true
    }
    val amountDecimals = when {
        kind == "native" && chain == Chain.TRON -> 6
        kind == "native" -> 18
        else -> decimals.toIntOrNull() ?: 18
    }
    val precisionTooHigh = kind != "erc721" && kind != "erc1155" &&
        runCatching {
            java.math.BigDecimal(amount.trim()).stripTrailingZeros().scale() > amountDecimals
        }.getOrDefault(false)

    GvCard {
        Text(stringResource(R.string.watch_tab_send), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val options = if (chain == Chain.EVM) {
                listOf("native" to stringResource(R.string.watch_native), "erc20" to "ERC-20",
                    "erc721" to "ERC-721", "erc1155" to "ERC-1155")
            } else {
                listOf("native" to "TRX", "trc20" to "TRC-20")
            }
            options.forEach { (value, title) ->
                GvChip(
                    text = title,
                    selected = kind == value,
                    onClick = {
                        kind = value
                        if (value == "native") {
                            contract = ""
                            selectedToken = null
                        }
                    }
                )
            }
        }
        if (kind != "native") {
            if (chain == Chain.EVM && kind == "erc20") {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    vm.tokens.filter { it.chainId == chain.id }.forEach { token ->
                        GvChip(
                            text = token.symbol,
                            selected = selectedToken == token,
                            onClick = {
                                selectedToken = token
                                contract = token.contract
                                decimals = token.decimals.toString()
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            QrInputField(
                value = contract,
                onValueChange = { contract = it },
                label = if (chain == Chain.TRON) stringResource(R.string.watch_trc20_contract) else stringResource(R.string.watch_contract_address),
                showQr = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (chain == Chain.EVM && kind == "erc20") {
                Spacer(Modifier.height(10.dp))
                QrInputField(
                    value = decimals,
                    onValueChange = { decimals = it.filter(Char::isDigit).take(2) },
                    label = stringResource(R.string.watch_decimals),
                    showQr = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        QrInputField(
            value = to,
            onValueChange = { to = it },
            label = stringResource(R.string.watch_recipient_address),
            showQr = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (addressInvalid) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.watch_invalid_address_format),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(10.dp))
        QrInputField(
            value = amount,
            onValueChange = { amount = it },
            label = when (kind) {
                "erc721" -> stringResource(R.string.watch_token_id)
                "erc1155" -> stringResource(R.string.watch_erc1155_amount)
                else -> stringResource(R.string.watch_amount)
            },
            showQr = false,
            modifier = Modifier.fillMaxWidth()
        )
        if (precisionTooHigh) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.watch_amount_precision, amountDecimals),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        } else if (kind == "native") {
            val available = vm.networkBalance(vm.selectedNetwork, total = false)?.let { balance ->
                when (chain) {
                    Chain.EVM -> EvmRpc.formatUnits(balance, 18)
                    Chain.TRON -> TronRpc.formatSun(balance)
                    else -> null
                }
            }
            available?.let {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.watch_chain_available, it, symbol),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_build_sign_request),
            enabled = !vm.busy && to.isNotBlank() && amount.isNotBlank() &&
                !addressInvalid && !precisionTooHigh,
            onClick = {
                if (chain == Chain.EVM) {
                    vm.buildEvmTransfer(
                        to, amount, kind, contract,
                        decimals.toIntOrNull() ?: 18
                    ) {}
                } else {
                    vm.buildTronTransfer(
                        to, amount, contract,
                        decimals.toIntOrNull() ?: 6
                    ) {}
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        if (kind != "native") {
            TextButton(onClick = onAddToken) { Text(stringResource(R.string.watch_add_token)) }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (chain == Chain.EVM) {
                stringResource(R.string.watch_evm_fee_note)
            } else {
                stringResource(R.string.watch_tron_fee_note)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        vm.message?.let {
            Spacer(Modifier.height(8.dp))
            GvBanner(it, error = true)
        }
    }
}

@Composable
private fun TronActionsCard(vm: WatchViewModel) {
    var amount by remember { mutableStateOf("") }
    var delegateAmount by remember { mutableStateOf("") }
    var lockDays by remember { mutableStateOf("3") }
    var resource by remember { mutableStateOf("BANDWIDTH") }
    var receiver by remember { mutableStateOf("") }
    var lock by remember { mutableStateOf(false) }
    var witness by remember { mutableStateOf("") }
    var votes by remember { mutableStateOf("") }
    var txIdInput by remember { mutableStateOf("") }
    var signedJsonInput by remember { mutableStateOf("") }
    var permissions by remember { mutableStateOf<WatchViewModel.TronPermissions?>(null) }
    var editingOwner by remember { mutableStateOf(false) }
    var editingActive by remember { mutableStateOf(-1) }
    val state = vm.tronState
    LaunchedEffect(vm.tronPermissions) {
        if (vm.tronPermissions != null) permissions = vm.tronPermissions
    }

    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.watch_tron_resources), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.loadChain(Chain.TRON) }) { Text(stringResource(R.string.watch_refresh)) }
        }
        state?.let { info ->
            GvKeyValue(stringResource(R.string.watch_tron_bandwidth), info.bandwidth.toString())
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.watch_tron_energy), info.energy.toString())
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.watch_tron_frozen_bw), TronRpc.formatSun(java.math.BigInteger.valueOf(info.frozenBandwidth)))
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.watch_tron_frozen_energy), TronRpc.formatSun(java.math.BigInteger.valueOf(info.frozenEnergy)))
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.watch_tron_rewards), "${TronRpc.formatSun(java.math.BigInteger.valueOf(info.rewards))} TRX")
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.watch_tron_votes), info.voteCount.toString())
            info.votes.take(3).forEach { (address, count) ->
                Spacer(Modifier.height(4.dp))
                Text("$address · $count", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            GvKeyValue(
                stringResource(R.string.watch_tron_permission_owner),
                "${info.ownerThreshold}/${info.ownerKeyCount}"
            )
            Spacer(Modifier.height(6.dp))
            GvKeyValue(
                stringResource(R.string.watch_tron_permission_active),
                "${info.activeThreshold}/${info.activeKeyCount}"
            )
            if (info.isMultisig) {
                Spacer(Modifier.height(6.dp))
                StatusTag(
                    stringResource(R.string.watch_tron_multisig),
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.watch_tron_permission_title),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.watch_tron_permission_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val current = permissions
        if (current == null) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.watch_tron_permission_load_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            TronPermissionRow(
                label = "Owner",
                permission = current.owner,
                onEdit = { editingOwner = true }
            )
            current.actives.forEachIndexed { index, permission ->
                TronPermissionRow(
                    label = "Active ${permission.id}",
                    permission = permission,
                    onEdit = { editingActive = index }
                )
            }
            Spacer(Modifier.height(8.dp))
            GvSecondaryButton(
                text = stringResource(R.string.watch_tron_permission_add_active),
                enabled = !vm.busy && current.actives.size < 8 &&
                    vm.tronAccountAddress != null,
                onClick = {
                    val address = vm.tronAccountAddress ?: return@GvSecondaryButton
                    val nextId = (current.actives.maxOfOrNull { it.id } ?: 1) + 1
                    val draft = WatchViewModel.TronPermissionDraft(
                        type = 2,
                        id = nextId,
                        name = "active",
                        threshold = 1,
                        parentId = 0,
                        operations = org.gapvault.core.tron.TronPermission.DEFAULT_ACTIVE_OPERATIONS,
                        keys = listOf(WatchViewModel.TronPermissionKey(address, 1))
                    )
                    permissions = current.copy(actives = current.actives + draft)
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.watch_tron_permission_self_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_tron_permission_submit),
                enabled = !vm.busy,
                onClick = { vm.buildTronPermissionUpdate(current.owner, current.actives) {} },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.watch_tron_stake_title), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = amount,
            onValueChange = { amount = it },
            label = stringResource(R.string.watch_amount_symbol, "TRX"),
            showQr = false,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvSegmented(
            options = listOf(
                stringResource(R.string.watch_tron_bandwidth),
                stringResource(R.string.watch_tron_energy)
            ),
            selected = if (resource == "ENERGY") 1 else 0,
            onSelect = { resource = if (it == 1) "ENERGY" else "BANDWIDTH" }
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvPrimaryButton(
                text = stringResource(R.string.watch_tron_stake),
                enabled = !vm.busy && amount.isNotBlank(),
                onClick = { vm.buildTronAction("freeze", amountText = amount, resource = resource) {} },
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_tron_unstake),
                enabled = !vm.busy && amount.isNotBlank(),
                onClick = { vm.buildTronAction("unfreeze", amountText = amount, resource = resource) {} },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.watch_tron_delegate_title), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = delegateAmount,
            onValueChange = { delegateAmount = it },
            label = stringResource(R.string.watch_amount_symbol, "TRX"),
            showQr = false,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = receiver,
            onValueChange = { receiver = it },
            label = stringResource(R.string.watch_tron_receiver),
            showQr = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = lock, onCheckedChange = { lock = it })
            Text(stringResource(R.string.watch_tron_lock), style = MaterialTheme.typography.bodySmall)
        }
        if (lock) {
            QrInputField(
                value = lockDays,
                onValueChange = { lockDays = it.filter(Char::isDigit) },
                label = stringResource(R.string.watch_tron_lock_days),
                showQr = false,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(
            stringResource(R.string.watch_tron_lock_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        GvPrimaryButton(
            text = stringResource(R.string.watch_tron_delegate),
            enabled = !vm.busy && delegateAmount.isNotBlank() && receiver.isNotBlank() &&
                (!lock || (lockDays.toIntOrNull() ?: 0) >= 3),
            onClick = {
                vm.buildTronAction(
                    "delegate",
                    amountText = delegateAmount,
                    resource = resource,
                    receiver = receiver,
                    lock = lock,
                    lockDays = lockDays.toIntOrNull() ?: 3
                ) {}
            },
            modifier = Modifier.fillMaxWidth()
        )
        if (vm.tronDelegations.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.watch_tron_no_delegations),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.watch_tron_delegation_list),
                style = MaterialTheme.typography.titleSmall
            )
            vm.tronDelegations.forEach { delegation ->
                TronDelegationRow(vm, delegation)
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.watch_tron_vote_title), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.watch_tron_vote_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (vm.tronWitnesses.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(
                    if (vm.chainLoading) {
                        R.string.watch_tron_witness_loading
                    } else {
                        R.string.watch_tron_witness_empty
                    }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            vm.tronWitnesses.forEach { candidate ->
                val selected = witness == candidate.address
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            witness = candidate.address
                            if (votes.isBlank()) {
                                votes = state?.voteCount?.toString().orEmpty()
                            }
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            candidate.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            stringResource(
                                R.string.watch_tron_witness_meta,
                                candidate.apy.toPlainString(),
                                candidate.voteCount
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected) {
                        StatusTag(
                            stringResource(R.string.watch_tron_witness_selected),
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = votes,
            onValueChange = { votes = it.filter(Char::isDigit) },
            label = stringResource(R.string.watch_tron_vote_count),
            showQr = false,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_tron_vote),
            enabled = !vm.busy && witness.isNotBlank() && votes.isNotBlank(),
            onClick = { vm.buildTronAction("vote", witness = witness, voteCount = votes) {} },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))
        GvSecondaryButton(
            text = stringResource(R.string.watch_tron_claim),
            enabled = !vm.busy,
            onClick = { vm.buildTronAction("claimReward") {} },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvSecondaryButton(
            text = stringResource(R.string.watch_tron_withdraw_expire),
            enabled = !vm.busy,
            onClick = { vm.buildTronAction("withdrawExpire") {} },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvSecondaryButton(
            text = stringResource(R.string.watch_tron_cancel_unfreeze),
            enabled = !vm.busy,
            onClick = { vm.buildTronAction("cancelUnfreeze") {} },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.watch_tron_fetch_title), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        GvSecondaryButton(
            text = stringResource(R.string.watch_tron_pending_fetch),
            enabled = !vm.busy,
            onClick = { vm.fetchTronPending {} },
            modifier = Modifier.fillMaxWidth()
        )
        if (vm.tronPendingCount > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.watch_tron_pending_count, vm.tronPendingCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = txIdInput,
            onValueChange = { txIdInput = it.trim() },
            label = stringResource(R.string.watch_tron_txid),
            showQr = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_tron_fetch),
            enabled = !vm.busy && txIdInput.isNotBlank(),
            onClick = { vm.fetchTronTransaction(txIdInput) { ok -> if (ok) txIdInput = "" } },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.watch_tron_import_title), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.watch_tron_import_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = signedJsonInput,
            onValueChange = { signedJsonInput = it },
            label = stringResource(R.string.watch_tron_signed_json),
            singleLine = false,
            minLines = 3,
            maxLines = 6,
            showQr = false,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvSecondaryButton(
            text = stringResource(R.string.watch_tron_import),
            enabled = !vm.busy && signedJsonInput.isNotBlank(),
            onClick = { vm.importTronSigned(signedJsonInput) { ok -> if (ok) signedJsonInput = "" } },
            modifier = Modifier.fillMaxWidth()
        )
    }

    val editable = permissions
    if (editingOwner && editable != null) {
        TronPermissionDialog(
            title = "Owner",
            initial = editable.owner,
            active = false,
            onDismiss = { editingOwner = false },
            onConfirm = { updated ->
                permissions = editable.copy(owner = updated)
                editingOwner = false
            }
        )
    }
    if (editingActive >= 0 && editable != null && editingActive < editable.actives.size) {
        val index = editingActive
        TronPermissionDialog(
            title = "Active ${editable.actives[index].id}",
            initial = editable.actives[index],
            active = true,
            onDismiss = { editingActive = -1 },
            onRemove = if (editable.actives.size > 1) {
                {
                    permissions = editable.copy(
                        actives = editable.actives.filterIndexed { position, _ ->
                            position != index
                        }
                    )
                    editingActive = -1
                }
            } else {
                null
            },
            onConfirm = { updated ->
                val actives = editable.actives.toMutableList().apply { this[index] = updated }
                permissions = editable.copy(actives = actives)
                editingActive = -1
            }
        )
    }

    vm.tronMultisig?.let { pending ->
        TronMultisigDialog(vm, pending)
    }
}

@Composable
private fun TronPermissionRow(
    label: String,
    permission: WatchViewModel.TronPermissionDraft,
    onEdit: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "$label · ${permission.name}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stringResource(
                        R.string.watch_tron_permission_keys_summary,
                        permission.threshold,
                        permission.keys.size
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (permission.type == org.gapvault.core.tron.TronPermission.TYPE_ACTIVE) {
                    Text(
                        stringResource(
                            R.string.watch_tron_permission_operations_summary,
                            org.gapvault.core.tron.TronPermission.allowedOperationCount(
                                permission.operations
                            )
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(onClick = onEdit) {
                Text(stringResource(R.string.watch_tron_permission_edit))
            }
        }
        permission.keys.forEach { key ->
            Text(
                "${key.address} · ${key.weight}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class TronPermissionKeyDraft(
    val address: String,
    val weight: String
)

private val TronLinkBlue = Color(0xFF2B6BF3)

private data class TronOperationGroup(
    val titleRes: Int,
    val options: List<Pair<Int, Int>>
)

/** 与 TronLink 权限页一致的操作分组与顺序。 */
private val TRON_OPERATION_GROUPS = listOf(
    TronOperationGroup(
        R.string.watch_tron_perm_group_assets,
        listOf(
            1 to R.string.watch_tron_perm_op_transfer,
            54 to R.string.watch_tron_perm_op_freeze_v2,
            55 to R.string.watch_tron_perm_op_unfreeze_v2,
            59 to R.string.watch_tron_perm_op_cancel_unfreeze,
            56 to R.string.watch_tron_perm_op_withdraw,
            57 to R.string.watch_tron_perm_op_delegate,
            58 to R.string.watch_tron_perm_op_undelegate,
            11 to R.string.watch_tron_perm_op_freeze_v1,
            12 to R.string.watch_tron_perm_op_unfreeze_v1
        )
    ),
    TronOperationGroup(
        R.string.watch_tron_perm_group_contract,
        listOf(
            31 to R.string.watch_tron_perm_op_trigger_contract,
            30 to R.string.watch_tron_perm_op_create_contract,
            33 to R.string.watch_tron_perm_op_update_setting,
            45 to R.string.watch_tron_perm_op_update_energy,
            48 to R.string.watch_tron_perm_op_clear_abi
        )
    ),
    TronOperationGroup(
        R.string.watch_tron_perm_group_account,
        listOf(
            0 to R.string.watch_tron_perm_op_create_account,
            46 to R.string.watch_tron_perm_op_update_permissions,
            10 to R.string.watch_tron_perm_op_update_name
        )
    ),
    TronOperationGroup(
        R.string.watch_tron_perm_group_representatives,
        listOf(
            4 to R.string.watch_tron_perm_op_vote,
            13 to R.string.watch_tron_perm_op_reward,
            16 to R.string.watch_tron_perm_op_proposal_create,
            17 to R.string.watch_tron_perm_op_proposal_approve,
            18 to R.string.watch_tron_perm_op_proposal_delete,
            5 to R.string.watch_tron_perm_op_sr_create,
            8 to R.string.watch_tron_perm_op_sr_update,
            49 to R.string.watch_tron_perm_op_brokerage
        )
    ),
    TronOperationGroup(
        R.string.watch_tron_perm_group_trc10,
        listOf(
            2 to R.string.watch_tron_perm_op_trc10_transfer,
            9 to R.string.watch_tron_perm_op_trc10_participate,
            6 to R.string.watch_tron_perm_op_trc10_issue,
            15 to R.string.watch_tron_perm_op_trc10_update,
            14 to R.string.watch_tron_perm_op_trc10_unfreeze
        )
    ),
    TronOperationGroup(
        R.string.watch_tron_perm_group_bancor,
        listOf(
            44 to R.string.watch_tron_perm_op_bancor_execute,
            41 to R.string.watch_tron_perm_op_bancor_create,
            42 to R.string.watch_tron_perm_op_bancor_inject,
            43 to R.string.watch_tron_perm_op_bancor_withdraw
        )
    )
)

@Composable
private fun TronOperationSelector(
    operations: String,
    onChange: (String) -> Unit
) {
    var pickerOpen by remember { mutableStateOf(false) }
    val selected = org.gapvault.core.tron.TronPermission.allowedOperationCount(operations)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.watch_tron_permission_operations_selected, selected),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { pickerOpen = true }) {
            Text(stringResource(R.string.watch_tron_permission_edit))
        }
    }
    if (pickerOpen) {
        TronOperationPickerDialog(
            initial = operations,
            onDismiss = { pickerOpen = false },
            onConfirm = { updated ->
                onChange(updated)
                pickerOpen = false
            }
        )
    }
}

@Composable
private fun TronOperationPickerDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var operations by remember { mutableStateOf(initial) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        stringResource(R.string.watch_tron_permission_operations),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.watch_tron_permission_operations_selected,
                            org.gapvault.core.tron.TronPermission
                                .allowedOperationCount(operations)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        TRON_OPERATION_GROUPS.forEach { group ->
                            Text(
                                stringResource(group.titleRes),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
                            )
                            group.options.forEach { (type, labelRes) ->
                                val checked = org.gapvault.core.tron.TronPermission
                                    .hasOperation(operations, type)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            operations = org.gapvault.core.tron.TronPermission
                                                .setOperation(operations, type, !checked)
                                        }
                                        .padding(vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TronLinkCheckbox(checked)
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        stringResource(labelRes),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    HorizontalDivider()
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.watch_tron_permission_cancel))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { onConfirm(operations) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TronLinkBlue
                            )
                        ) {
                            Text(
                                stringResource(R.string.watch_tron_permission_operations_confirm)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TronLinkCheckbox(checked: Boolean) {
    val color = if (checked) TronLinkBlue else MaterialTheme.colorScheme.outline
    Box(
        Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (checked) TronLinkBlue else Color.Transparent)
            .border(1.5.dp, color, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                Icons.Outlined.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun TronPermissionDialog(
    title: String,
    initial: WatchViewModel.TronPermissionDraft,
    active: Boolean,
    onDismiss: () -> Unit,
    onRemove: (() -> Unit)? = null,
    onConfirm: (WatchViewModel.TronPermissionDraft) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var threshold by remember { mutableStateOf(initial.threshold.toString()) }
    var operations by remember { mutableStateOf(initial.operations) }
    var keys by remember {
        mutableStateOf(
            initial.keys.map { TronPermissionKeyDraft(it.address, it.weight.toString()) }
        )
    }
    var error by remember { mutableStateOf<String?>(null) }
    val contentScroll = rememberScrollState()
    var previousKeyCount by remember { mutableStateOf(keys.size) }
    LaunchedEffect(keys.size) {
        if (keys.size > previousKeyCount) {
            withFrameNanos { }
            withFrameNanos { }
            contentScroll.animateScrollTo(contentScroll.maxValue)
        }
        previousKeyCount = keys.size
    }
    val noKeysMessage = stringResource(R.string.wvm_tron_permission_no_keys)
    val tooManyKeysMessage = stringResource(
        R.string.wvm_tron_permission_too_many_keys,
        org.gapvault.core.tron.TronPermission.MAX_KEYS
    )
    val badWeightMessage = stringResource(R.string.wvm_tron_permission_bad_weight)
    val badThresholdMessage = stringResource(R.string.wvm_tron_permission_bad_threshold)
    val badAddressMessage = stringResource(R.string.wvm_invalid_tron_address)
    val nameTooLongMessage = stringResource(R.string.wvm_tron_permission_name_too_long)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 600.dp)
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(12.dp))
                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(contentScroll),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = {
                                Text(stringResource(R.string.watch_tron_permission_name))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = threshold,
                            onValueChange = { threshold = it.filter(Char::isDigit) },
                            label = {
                                Text(stringResource(R.string.watch_tron_permission_threshold))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (active) {
                            Text(
                                stringResource(R.string.watch_tron_permission_operations),
                                style = MaterialTheme.typography.titleSmall
                            )
                            TronOperationSelector(operations) { updated ->
                                operations = updated
                            }
                            Text(
                                stringResource(
                                    R.string.watch_tron_permission_operations_preserved
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.watch_tron_permission_keys),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                enabled = keys.size <
                                    org.gapvault.core.tron.TronPermission.MAX_KEYS,
                                onClick = {
                                    keys = keys + TronPermissionKeyDraft("", "1")
                                    error = null
                                }
                            ) {
                                Text(stringResource(R.string.watch_tron_permission_add_key))
                            }
                        }
                        keys.forEachIndexed { index, key ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = key.address,
                                    onValueChange = { value ->
                                        keys = keys.toMutableList().apply {
                                            this[index] = key.copy(address = value.trim())
                                        }
                                    },
                                    label = {
                                        Text(
                                            stringResource(
                                                R.string.watch_tron_permission_key_address
                                            )
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                OutlinedTextField(
                                    value = key.weight,
                                    onValueChange = { value ->
                                        keys = keys.toMutableList().apply {
                                            this[index] = key.copy(
                                                weight = value.filter(Char::isDigit)
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            stringResource(
                                                R.string.watch_tron_permission_key_weight
                                            )
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier.width(84.dp)
                                )
                                IconButton(
                                    onClick = {
                                        keys = keys.filterIndexed { position, _ ->
                                            position != index
                                        }
                                    },
                                    enabled = keys.size > 1
                                ) {
                                    Icon(
                                        Icons.Outlined.Delete,
                                        contentDescription = stringResource(
                                            R.string.watch_tron_permission_remove
                                        )
                                    )
                                }
                            }
                        }

                    }
                    // 错误提示固定在滚动区外，键盘弹出时仍可见。
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        onRemove?.let { remove ->
                            TextButton(onClick = remove) {
                                Text(
                                    stringResource(R.string.watch_tron_permission_remove),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.watch_tron_permission_cancel))
                        }
                        TextButton(
                            onClick = {
                                val value = threshold.toIntOrNull()
                                val parsedKeys = keys.map { draft ->
                                    WatchViewModel.TronPermissionKey(
                                        draft.address.trim(),
                                        draft.weight.toIntOrNull() ?: 0
                                    )
                                }
                                val invalid = when {
                                    parsedKeys.isEmpty() -> noKeysMessage
                                    parsedKeys.size >
                                        org.gapvault.core.tron.TronPermission.MAX_KEYS ->
                                        tooManyKeysMessage
                                    parsedKeys.any { it.weight <= 0 } -> badWeightMessage
                                    parsedKeys.any {
                                        !it.address.startsWith("T") ||
                                            it.address.length != 34
                                    } -> badAddressMessage
                                    parsedKeys.map { it.address.lowercase() }.distinct().size !=
                                        parsedKeys.size -> badAddressMessage
                                    value == null || value < 1 ||
                                        value.toLong() > parsedKeys.sumOf { it.weight.toLong() } ->
                                        badThresholdMessage
                                    name.trim().toByteArray(Charsets.UTF_8).size > 32 ->
                                        nameTooLongMessage
                                    else -> null
                                }
                                if (invalid != null) {
                                    error = invalid
                                    return@TextButton
                                }
                                onConfirm(
                                    initial.copy(
                                        name = name.trim().ifBlank { initial.name },
                                        threshold = value ?: 1,
                                        operations = operations,
                                        keys = parsedKeys
                                    )
                                )
                            }
                        ) {
                            Text(stringResource(R.string.watch_tron_permission_save))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TronDelegationRow(
    vm: WatchViewModel,
    delegation: WatchViewModel.TronDelegation
) {
    val now = System.currentTimeMillis() / 1000
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            delegation.receiver,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (delegation.bandwidthSun > 0) {
            TronDelegationLine(
                label = stringResource(R.string.watch_tron_reclaim_bandwidth),
                sun = delegation.bandwidthSun,
                expire = delegation.bandwidthExpire,
                now = now,
                onReclaim = { vm.reclaimTronDelegation(delegation, "BANDWIDTH") }
            )
        }
        if (delegation.energySun > 0) {
            TronDelegationLine(
                label = stringResource(R.string.watch_tron_reclaim_energy),
                sun = delegation.energySun,
                expire = delegation.energyExpire,
                now = now,
                onReclaim = { vm.reclaimTronDelegation(delegation, "ENERGY") }
            )
        }
    }
}

@Composable
private fun TronDelegationLine(
    label: String,
    sun: Long,
    expire: Long,
    now: Long,
    onReclaim: () -> Unit
) {
    val locked = expire > now
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "$label · ${TronRpc.formatSun(java.math.BigInteger.valueOf(sun))} TRX",
                style = MaterialTheme.typography.bodySmall
            )
            if (expire > 0L) {
                Text(
                    if (locked) {
                        stringResource(R.string.watch_tron_locked_until, formatTronTime(expire))
                    } else {
                        stringResource(R.string.watch_tron_unlockable)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        TextButton(onClick = onReclaim, enabled = !locked) {
            Text(stringResource(R.string.watch_tron_reclaim))
        }
    }
}

private fun formatTronTime(epochSeconds: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(epochSeconds * 1000L))

/** 秒级时间戳 → 本地时间；用于门罗交易列表。 */
private fun formatEpochTime(epochSeconds: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(epochSeconds * 1000L))

@Composable
private fun TronMultisigDialog(vm: WatchViewModel, pending: WatchViewModel.TronMultisig) {
    AlertDialog(
        onDismissRequest = vm::dismissTronMultisig,
        title = { Text(stringResource(R.string.watch_tron_multisig_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.watch_tron_weight, pending.currentWeight, pending.threshold),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    if (pending.enough) {
                        stringResource(R.string.watch_tron_ready)
                    } else {
                        stringResource(R.string.watch_tron_waiting)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (pending.enough) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
                if (pending.approved.isNotEmpty()) {
                    Text(
                        stringResource(R.string.watch_tron_approved, pending.approved.size),
                        style = MaterialTheme.typography.labelSmall
                    )
                    pending.approved.forEach { address ->
                        Text(
                            address,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
                Text(
                    stringResource(R.string.watch_tron_txid),
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    pending.txId,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace
                )
                AnimatedQr("GVT1${pending.signedJson}")
                Text(
                    stringResource(R.string.watch_tron_signed_qr_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = vm::broadcastTronMultisig, enabled = !vm.busy) {
                Text(stringResource(R.string.watch_tron_broadcast))
            }
        },
        dismissButton = {
            TextButton(onClick = vm::dismissTronMultisig) {
                Text(stringResource(R.string.watch_close))
            }
        }
    )
}

@Composable
private fun NativeTransferCard(vm: WatchViewModel, chain: Chain) {
    var to by remember(chain) { mutableStateOf("") }
    var amount by remember(chain) { mutableStateOf("") }
    var memo by remember(chain) { mutableStateOf("") }
    var destinationTag by remember(chain) { mutableStateOf("") }

    GvCard {
        Text(stringResource(R.string.watch_send_symbol, chain.symbol), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(10.dp))
        QrInputField(
            value = to,
            onValueChange = { to = it },
            label = stringResource(R.string.watch_recipient_address),
            showQr = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        QrInputField(
            value = amount,
            onValueChange = { amount = it },
            label = stringResource(R.string.watch_amount_symbol, chain.symbol),
            showQr = false,
            modifier = Modifier.fillMaxWidth()
        )
        if (chain == Chain.COSMOS) {
            Spacer(Modifier.height(10.dp))
            QrInputField(
                value = memo,
                onValueChange = { memo = it },
                label = stringResource(R.string.watch_memo_optional),
                showQr = false,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (chain == Chain.XRP) {
            Spacer(Modifier.height(10.dp))
            QrInputField(
                value = destinationTag,
                onValueChange = { destinationTag = it.filter(Char::isDigit).take(10) },
                label = stringResource(R.string.watch_dest_tag_optional),
                showQr = false,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(14.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_build_sign_request),
            enabled = !vm.busy && to.isNotBlank() && amount.isNotBlank(),
            onClick = {
                when (chain) {
                    Chain.SOLANA -> vm.buildSolanaTransfer(to, amount) {}
                    Chain.COSMOS -> vm.buildCosmosTransfer(to, amount, memo) {}
                    Chain.XRP -> vm.buildXrpTransfer(to, amount, destinationTag) {}
                    Chain.TON -> vm.buildTonTransfer(to, amount) {}
                    Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC ->
                        vm.buildUtxoTransfer(to, amount) {}
                    else -> Unit
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when (chain) {
                Chain.SOLANA -> stringResource(R.string.watch_solana_fee_note)
                Chain.COSMOS -> stringResource(R.string.watch_cosmos_fee_note)
                Chain.XRP -> stringResource(R.string.watch_xrp_fee_note)
                Chain.TON -> stringResource(R.string.watch_ton_fee_note)
                Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC ->
                    stringResource(R.string.wvm_utxo_fee_note)
                else -> ""
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        vm.message?.let {
            Spacer(Modifier.height(8.dp))
            GvBanner(it, error = true)
        }
    }
}

@Composable
private fun AddTokenDialog(vm: WatchViewModel, chain: Chain, onDismiss: () -> Unit) {
    var contract by remember { mutableStateOf("") }
    var symbol by remember { mutableStateOf("") }
    var decimals by remember { mutableStateOf(if (chain == Chain.TRON) "6" else "18") }
    val scope = rememberCoroutineScope()
    var discovered by remember { mutableStateOf<List<EvmRpc.DiscoveredToken>>(emptyList()) }
    var discovering by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.watch_add_chain_token, chain.displayName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (chain == Chain.EVM) {
                    TextButton(
                        enabled = !discovering,
                        onClick = {
                            val account = vm.allChainAccounts
                                .firstOrNull { it.second.chain == Chain.EVM }?.second
                            if (account == null) return@TextButton
                            discovering = true
                            scope.launch {
                                discovered = withContext(Dispatchers.IO) {
                                    runCatching {
                                        EvmRpc.discoverTokens(vm.evmRpcFor(), account.address)
                                    }.getOrDefault(emptyList())
                                }
                                discovering = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (discovering) {
                                stringResource(R.string.watch_querying)
                            } else {
                                stringResource(R.string.watch_token_discover)
                            }
                        )
                    }
                    discovered.forEach { token ->
                        GvChip(
                            text = "${token.symbol} · ${token.contract.take(10)}…",
                            selected = contract.equals(token.contract, ignoreCase = true),
                            onClick = {
                                contract = token.contract
                                symbol = token.symbol.uppercase().take(10)
                                decimals = token.decimals.toString()
                            }
                        )
                    }
                }
                QrInputField(
                    value = contract,
                    onValueChange = { contract = it },
                    label = stringResource(R.string.watch_contract_address),
                    showQr = true,
                    modifier = Modifier.fillMaxWidth()
                )
                QrInputField(
                    value = symbol,
                    onValueChange = { symbol = it.uppercase().take(10) },
                    label = stringResource(R.string.watch_symbol),
                    showQr = false,
                    modifier = Modifier.fillMaxWidth()
                )
                QrInputField(
                    value = decimals,
                    onValueChange = { decimals = it.filter(Char::isDigit).take(2) },
                    label = stringResource(R.string.watch_decimals),
                    showQr = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                vm.addToken(chain, contract, symbol, decimals) { ok -> if (ok) onDismiss() }
            }) { Text(stringResource(R.string.watch_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.watch_cancel)) } }
    )
}

/** Cosmos 质押、治理与 IBC 操作；请求统一由冷端核对并签名。 */
@Composable
private fun CosmosActionsCard(vm: WatchViewModel) {
    var validator by remember { mutableStateOf("") }
    var newValidator by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf("") }
    var voteIndex by remember { mutableIntStateOf(0) }
    var port by remember { mutableStateOf("transfer") }
    var channel by remember { mutableStateOf("channel-0") }
    var receiver by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var validators by remember { mutableStateOf<List<CosmosRpc.ValidatorInfo>>(emptyList()) }
    var proposals by remember { mutableStateOf<List<CosmosRpc.ProposalInfo>>(emptyList()) }
    var validatorMenu by remember { mutableStateOf(false) }
    var proposalMenu by remember { mutableStateOf(false) }
    val voteOptions = listOf(
        "YES" to stringResource(R.string.watch_cosmos_vote_yes),
        "NO" to stringResource(R.string.watch_cosmos_vote_no),
        "ABSTAIN" to stringResource(R.string.watch_cosmos_vote_abstain),
        "NO_WITH_VETO" to stringResource(R.string.watch_cosmos_vote_veto)
    )

    GvCard {
        Text(
            stringResource(R.string.watch_cosmos_actions),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                QrInputField(
                    value = validator,
                    onValueChange = { validator = it },
                    label = stringResource(R.string.watch_cosmos_validator),
                    modifier = Modifier.fillMaxWidth()
                )
                Box(Modifier.fillMaxWidth().height(56.dp).clickable {
                    if (validators.isNotEmpty()) validatorMenu = true
                })
            }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = {
                scope.launch {
                    validators = withContext(Dispatchers.IO) {
                        runCatching { CosmosRpc.validators(vm.cosmosRest) }.getOrDefault(emptyList())
                    }
                    if (validators.isNotEmpty()) validatorMenu = true
                }
            }) {
                Text(
                    if (validators.isEmpty()) {
                        stringResource(R.string.watch_cosmos_load)
                    } else {
                        stringResource(R.string.watch_cosmos_pick)
                    }
                )
            }
            DropdownMenu(
                expanded = validatorMenu,
                onDismissRequest = { validatorMenu = false },
                modifier = Modifier.heightIn(max = 360.dp)
            ) {
                validators.forEach { item ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(item.moniker, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    item.operatorAddress.take(24) + "…",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            validator = item.operatorAddress
                            validatorMenu = false
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = amount,
            onValueChange = { amount = it },
            label = stringResource(R.string.watch_amount_symbol, "ATOM"),
            showQr = false,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvPrimaryButton(
                text = stringResource(R.string.watch_cosmos_delegate),
                enabled = !vm.busy && validator.isNotBlank() && amount.isNotBlank(),
                onClick = {
                    vm.buildCosmosMessage(
                        kind = "delegate", validator = validator, dstValidator = "",
                        proposalIdText = "", voteOption = "", sourcePort = "",
                        sourceChannel = "", receiver = "", amountText = amount, memo = ""
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_cosmos_undelegate),
                enabled = !vm.busy && validator.isNotBlank() && amount.isNotBlank(),
                onClick = {
                    vm.buildCosmosMessage(
                        kind = "undelegate", validator = validator, dstValidator = "",
                        proposalIdText = "", voteOption = "", sourcePort = "",
                        sourceChannel = "", receiver = "", amountText = amount, memo = ""
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = newValidator,
            onValueChange = { newValidator = it },
            label = stringResource(R.string.watch_cosmos_new_validator),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvSecondaryButton(
                text = stringResource(R.string.watch_cosmos_redelegate),
                enabled = !vm.busy && validator.isNotBlank() &&
                    newValidator.isNotBlank() && amount.isNotBlank(),
                onClick = {
                    vm.buildCosmosMessage(
                        kind = "redelegate", validator = validator, dstValidator = newValidator,
                        proposalIdText = "", voteOption = "", sourcePort = "",
                        sourceChannel = "", receiver = "", amountText = amount, memo = ""
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_cosmos_claim),
                enabled = !vm.busy && validator.isNotBlank(),
                onClick = {
                    vm.buildCosmosMessage(
                        kind = "withdraw_reward", validator = validator, dstValidator = "",
                        proposalIdText = "", voteOption = "", sourcePort = "",
                        sourceChannel = "", receiver = "", amountText = "", memo = ""
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = proposal,
                onValueChange = { proposal = it.filter(Char::isDigit).take(9) },
                label = { Text(stringResource(R.string.watch_cosmos_proposal)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = {
                scope.launch {
                    proposals = withContext(Dispatchers.IO) {
                        runCatching { CosmosRpc.votingProposals(vm.cosmosRest) }
                            .getOrDefault(emptyList())
                    }
                    if (proposals.isNotEmpty()) proposalMenu = true
                }
            }) {
                Text(
                    if (proposals.isEmpty()) {
                        stringResource(R.string.watch_cosmos_load)
                    } else {
                        stringResource(R.string.watch_cosmos_pick)
                    }
                )
            }
            DropdownMenu(
                expanded = proposalMenu,
                onDismissRequest = { proposalMenu = false },
                modifier = Modifier.heightIn(max = 360.dp)
            ) {
                proposals.forEach { item ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("#${item.id}", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        onClick = {
                            proposal = item.id.toString()
                            proposalMenu = false
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        GvSegmented(
            options = voteOptions.map { it.second },
            selected = voteIndex,
            onSelect = { voteIndex = it }
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvPrimaryButton(
                text = stringResource(R.string.watch_cosmos_vote),
                enabled = !vm.busy && proposal.isNotBlank(),
                onClick = {
                    vm.buildCosmosMessage(
                        kind = "vote", validator = "", dstValidator = "",
                        proposalIdText = proposal, voteOption = voteOptions[voteIndex].first,
                        sourcePort = "", sourceChannel = "", receiver = "",
                        amountText = "", memo = ""
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_cosmos_deposit),
                enabled = !vm.busy && proposal.isNotBlank() && amount.isNotBlank(),
                onClick = {
                    vm.buildCosmosMessage(
                        kind = "deposit", validator = "", dstValidator = "",
                        proposalIdText = proposal, voteOption = "", sourcePort = "",
                        sourceChannel = "", receiver = "", amountText = amount, memo = ""
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.watch_cosmos_ibc_title),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = port,
                onValueChange = { port = it.trim() },
                label = { Text(stringResource(R.string.watch_cosmos_port)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = channel,
                onValueChange = { channel = it.trim() },
                label = { Text(stringResource(R.string.watch_cosmos_channel)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = receiver,
            onValueChange = { receiver = it },
            label = stringResource(R.string.watch_cosmos_receiver),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_cosmos_ibc_send),
            enabled = !vm.busy && receiver.isNotBlank() && amount.isNotBlank() &&
                port.isNotBlank() && channel.isNotBlank(),
            onClick = {
                vm.buildCosmosMessage(
                    kind = "ibc_transfer", validator = "", dstValidator = "",
                    proposalIdText = "", voteOption = "", sourcePort = port,
                    sourceChannel = channel, receiver = receiver,
                    amountText = amount, memo = ""
                ) {}
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Solana SPL 代币与 Stake Program 操作。 */
@Composable
private fun SolanaActionsCard(vm: WatchViewModel) {
    var mint by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var dest by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var decimals by remember { mutableStateOf("") }
    var stakeAccount by remember { mutableStateOf("") }
    var validatorVote by remember { mutableStateOf("") }
    var solAmount by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf(true) }

    GvCard {
        Text(
            stringResource(R.string.watch_solana_token_title),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(10.dp))
        QrInputField(
            value = mint,
            onValueChange = { mint = it },
            label = stringResource(R.string.watch_solana_mint),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = source,
            onValueChange = { source = it },
            label = stringResource(R.string.watch_solana_source),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = dest,
            onValueChange = { dest = it },
            label = stringResource(R.string.watch_solana_dest),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it.filter(Char::isDigit) },
                label = { Text(stringResource(R.string.watch_solana_raw_amount)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = decimals,
                onValueChange = { decimals = it.filter(Char::isDigit).take(2) },
                label = { Text(stringResource(R.string.watch_solana_decimals)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvPrimaryButton(
                text = stringResource(R.string.watch_solana_send_token),
                enabled = !vm.busy && source.isNotBlank() && dest.isNotBlank() &&
                    amount.isNotBlank() && decimals.isNotBlank(),
                onClick = {
                    vm.buildSolanaSplTransfer(
                        mint = mint, source = source, destination = dest,
                        amountText = amount, decimalsText = decimals, checked = checked
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_solana_checked) + if (checked) " ✓" else "",
                onClick = { checked = !checked },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.watch_solana_stake_title),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = stakeAccount,
            onValueChange = { stakeAccount = it },
            label = stringResource(R.string.watch_solana_stake_account),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = validatorVote,
            onValueChange = { validatorVote = it },
            label = stringResource(R.string.watch_solana_validator_vote),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_solana_delegate),
            enabled = !vm.busy && stakeAccount.isNotBlank() && validatorVote.isNotBlank(),
            onClick = {
                vm.buildSolanaStake(
                    action = "delegate", stakeAccount = stakeAccount,
                    validator = validatorVote, amountText = ""
                ) {}
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvSecondaryButton(
                text = stringResource(R.string.watch_solana_deactivate),
                enabled = !vm.busy && stakeAccount.isNotBlank(),
                onClick = {
                    vm.buildSolanaStake(
                        action = "deactivate", stakeAccount = stakeAccount,
                        validator = "", amountText = ""
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_solana_withdraw),
                enabled = !vm.busy && stakeAccount.isNotBlank() && solAmount.isNotBlank(),
                onClick = {
                    vm.buildSolanaStake(
                        action = "withdraw", stakeAccount = stakeAccount,
                        validator = "", amountText = solAmount
                    ) {}
                },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = solAmount,
            onValueChange = { solAmount = it },
            label = stringResource(R.string.watch_amount_symbol, "SOL"),
            showQr = false,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvSecondaryButton(
            text = stringResource(R.string.watch_solana_create_stake),
            enabled = !vm.busy && solAmount.isNotBlank(),
            onClick = { vm.buildSolanaStakeCreate(solAmount) {} },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.watch_solana_create_stake_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private val nftImageCache = LruCache<String, Bitmap>(24)

/** NFT 缩略图；加载失败时显示名称首字母。 */
@Composable
private fun NftThumbnail(url: String?, label: String) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        val source = url?.takeIf { it.startsWith("https://") } ?: return@LaunchedEffect
        nftImageCache.get(source)?.let {
            bitmap = it
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(source).openConnection()
                if (connection is java.net.HttpURLConnection) {
                    connection.connectTimeout = 5_000
                    connection.readTimeout = 5_000
                    connection.setRequestProperty("Accept", "image/*")
                }
                connection.getInputStream().use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        if (loaded != null) {
            nftImageCache.put(source, loaded)
            bitmap = loaded
        }
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } ?: Text(
            label.take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

/** TON NFT 列表与转移入口；进入页面自动拉取，失败可重试。 */
@Composable
private fun TonNftSection(vm: WatchViewModel) {
    val account = vm.accountFor(Chain.TON)
    var items by remember { mutableStateOf<List<TonRpc.NftItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<TonRpc.NftItem?>(null) }

    LaunchedEffect(account?.address, reload) {
        val address = account?.address ?: return@LaunchedEffect
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { TonRpc.nftItems(vm.tonApi, address) }
        }
        loading = false
        result.onSuccess { items = it }
            .onFailure {
                items = emptyList()
                error = it.message ?: ""
            }
    }

    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.watch_ton_nft_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            if (loading) {
                LinearProgressIndicator(modifier = Modifier.width(64.dp))
            } else {
                IconButton(onClick = { reload += 1 }) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.watch_ton_nft_refresh)
                    )
                }
            }
        }
        when {
            error != null -> {
                Text(
                    stringResource(R.string.watch_ton_nft_error, error.orEmpty()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            !loading && items.isEmpty() -> {
                Text(
                    stringResource(R.string.watch_ton_nft_empty),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NftThumbnail(item.image, item.name)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.name, style = MaterialTheme.typography.titleSmall)
                        item.collection?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            item.address,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = { selected = item }) {
                        Text(stringResource(R.string.watch_ton_nft_transfer))
                    }
                }
            }
        }
    }

    selected?.let { item ->
        TonNftTransferDialog(vm, item, onDismiss = {
            selected = null
            reload += 1
        })
    }
}

@Composable
private fun TonNftTransferDialog(
    vm: WatchViewModel,
    nft: TonRpc.NftItem,
    onDismiss: () -> Unit
) {
    var to by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.watch_ton_nft_transfer_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(nft.name, style = MaterialTheme.typography.titleSmall)
                nft.collection?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    nft.address,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                QrInputField(
                    value = to,
                    onValueChange = { to = it },
                    label = stringResource(R.string.watch_ton_nft_new_owner),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.watch_ton_nft_fee_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                error?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = to.isNotBlank() && !vm.busy,
                onClick = {
                    vm.buildTonNftTransfer(nft.address, to) { result ->
                        if (result != null) onDismiss() else error = vm.message
                    }
                }
            ) {
                Text(stringResource(R.string.watch_ton_nft_transfer))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.watch_cancel))
            }
        }
    )
}

/** TON Jetton 代币转账。 */
@Composable
private fun TonActionsCard(vm: WatchViewModel) {
    var master by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var holdings by remember { mutableStateOf<List<TonRpc.JettonHolding>>(emptyList()) }
    var jettonMenu by remember { mutableStateOf(false) }
    val noTonAccount = stringResource(R.string.wvm_no_ton_account)

    GvCard {
        Text(
            stringResource(R.string.watch_ton_jetton_title),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                QrInputField(
                    value = master,
                    onValueChange = { master = it },
                    label = stringResource(R.string.watch_ton_jetton_master),
                    modifier = Modifier.fillMaxWidth()
                )
                Box(Modifier.fillMaxWidth().height(56.dp).clickable {
                    if (holdings.isNotEmpty()) jettonMenu = true
                })
            }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = {
                val account = vm.allChainAccounts
                    .firstOrNull { it.second.chain == Chain.TON }?.second
                if (account == null) {
                    vm.showMessage(noTonAccount)
                    return@TextButton
                }
                scope.launch {
                    holdings = withContext(Dispatchers.IO) {
                        runCatching { TonRpc.jettonHoldings(vm.tonApi, account.address) }
                            .getOrDefault(emptyList())
                    }
                    if (holdings.isNotEmpty()) jettonMenu = true
                }
            }) {
                Text(stringResource(R.string.watch_ton_load_jettons))
            }
            DropdownMenu(
                expanded = jettonMenu,
                onDismissRequest = { jettonMenu = false },
                modifier = Modifier.heightIn(max = 360.dp)
            ) {
                holdings.forEach { item ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    "${item.symbol} · ${TonRpc.formatUnits(
                                        item.balance.toBigIntegerOrNull() ?: java.math.BigInteger.ZERO,
                                        item.decimals
                                    )}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    item.master.take(28) + "…",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            master = item.master
                            jettonMenu = false
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = to,
            onValueChange = { to = it },
            label = stringResource(R.string.watch_recipient_address),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = amount,
            onValueChange = { amount = it.filter(Char::isDigit) },
            label = { Text(stringResource(R.string.watch_ton_jetton_amount)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_ton_jetton_send),
            enabled = !vm.busy && master.isNotBlank() && to.isNotBlank() && amount.isNotBlank(),
            onClick = {
                vm.buildTonJettonTransfer(
                    jettonMaster = master, to = to, jettonAmountText = amount
                ) {}
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** XRP 信任线、NFT 报价与托管。 */
@Composable
private fun XrpActionsCard(vm: WatchViewModel) {
    var currency by remember { mutableStateOf("") }
    var issuer by remember { mutableStateOf("") }
    var limit by remember { mutableStateOf("") }
    var offer by remember { mutableStateOf("") }
    var escrowOwner by remember { mutableStateOf("") }
    var escrowSeq by remember { mutableStateOf("") }
    var finishAfter by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("") }
    var escrowAmount by remember { mutableStateOf("") }

    GvCard {
        Text(
            stringResource(R.string.watch_xrp_actions),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.watch_xrp_trust_title),
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = currency,
                onValueChange = { currency = it.trim().uppercase().take(3) },
                label = { Text(stringResource(R.string.watch_xrp_currency)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = limit,
                onValueChange = { limit = it.filter { ch -> ch.isDigit() || ch == '.' } },
                label = { Text(stringResource(R.string.watch_xrp_limit)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = issuer,
            onValueChange = { issuer = it },
            label = stringResource(R.string.watch_xrp_issuer),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_xrp_trust_set),
            enabled = !vm.busy && currency.length == 3 && issuer.isNotBlank() && limit.isNotBlank(),
            onClick = {
                vm.buildXrpTx(
                    type = "TrustSet", onResult = {},
                    limitCurrency = currency, limitIssuer = issuer, limitValue = limit
                )
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.watch_xrp_nft_title),
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(6.dp))
        QrInputField(
            value = offer,
            onValueChange = { offer = it },
            label = stringResource(R.string.watch_xrp_offer_index),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvPrimaryButton(
                text = stringResource(R.string.watch_xrp_accept_buy),
                enabled = !vm.busy && offer.isNotBlank(),
                onClick = {
                    vm.buildXrpTx(
                        type = "NFTokenAcceptOffer", onResult = {},
                        offerIndex = offer, sellOffer = false
                    )
                },
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_xrp_accept_sell),
                enabled = !vm.busy && offer.isNotBlank(),
                onClick = {
                    vm.buildXrpTx(
                        type = "NFTokenAcceptOffer", onResult = {},
                        offerIndex = offer, sellOffer = true
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.watch_xrp_escrow_title),
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(6.dp))
        QrInputField(
            value = destination,
            onValueChange = { destination = it },
            label = stringResource(R.string.watch_recipient_address),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = escrowAmount,
                onValueChange = { escrowAmount = it },
                label = { Text(stringResource(R.string.watch_amount_symbol, "XRP")) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = finishAfter,
                onValueChange = { finishAfter = it.filter(Char::isDigit) },
                label = { Text(stringResource(R.string.watch_xrp_finish_after)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_xrp_escrow_create),
            enabled = !vm.busy && destination.isNotBlank() &&
                escrowAmount.isNotBlank() && finishAfter.isNotBlank(),
            onClick = {
                vm.buildXrpTx(
                    type = "EscrowCreate", onResult = {},
                    destination = destination, amountText = escrowAmount,
                    finishAfterText = finishAfter
                )
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        QrInputField(
            value = escrowOwner,
            onValueChange = { escrowOwner = it },
            label = stringResource(R.string.watch_xrp_escrow_owner),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = escrowSeq,
            onValueChange = { escrowSeq = it.filter(Char::isDigit) },
            label = { Text(stringResource(R.string.watch_xrp_escrow_seq)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GvSecondaryButton(
                text = stringResource(R.string.watch_xrp_escrow_finish),
                enabled = !vm.busy && escrowOwner.isNotBlank() && escrowSeq.isNotBlank(),
                onClick = {
                    vm.buildXrpTx(
                        type = "EscrowFinish", onResult = {},
                        escrowOwner = escrowOwner, escrowSequence = escrowSeq
                    )
                },
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_xrp_escrow_cancel),
                enabled = !vm.busy && escrowOwner.isNotBlank() && escrowSeq.isNotBlank(),
                onClick = {
                    vm.buildXrpTx(
                        type = "EscrowCancel", onResult = {},
                        escrowOwner = escrowOwner, escrowSequence = escrowSeq
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
