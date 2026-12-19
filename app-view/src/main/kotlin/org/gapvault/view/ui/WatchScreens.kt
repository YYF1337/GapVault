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
import org.gapvault.view.watch.BtcFeeRate
import org.gapvault.view.watch.WatchWalletConfig
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 观察端能查询余额的链；其余链只能保存地址（HBAR、FIL、CKB、DOT、ADA 等）。
 * XMR 需要导入 view key 才能查余额，但仍属于可查询范围。
 */
internal val watchBalanceChains = setOf(
    Chain.BTC, Chain.EVM, Chain.TRON, Chain.SOLANA, Chain.COSMOS, Chain.XRP,
    Chain.TON, Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC,
    Chain.XMR
) + AccountChainRpcSupport.chains

/** 网络二级页可汇总全部地址原生币余额的链；BTC 按钱包展示，XMR 使用 view-key 卡片。 */
private val watchTotalBalanceChains = watchBalanceChains - setOf(Chain.BTC, Chain.XMR)

@Composable
internal fun WatchHome(vm: WatchViewModel) {
    var importing by remember { mutableStateOf(false) }
    var addingAddress by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<ExportBundle?>(null) }

    // 三级导航：网络卡片 → 网络钱包列表 → 详情/操作页（与冷端一致的浏览方式）。
    var openNetworkKey by rememberSaveable { mutableStateOf<String?>(null) }
    var openWalletId by rememberSaveable { mutableStateOf<String?>(null) }
    var openChainOps by rememberSaveable { mutableStateOf(false) }
    // BTC 独立地址详情（label to account）；进程重建后回退到列表页即可。
    var openAddress by remember { mutableStateOf<Pair<String, ChainAccount>?>(null) }

    val openNetwork = openNetworkKey?.let { key ->
        NetworkCatalog.all.firstOrNull { it.networkKey == key }
    }
    val detailWallet = openWalletId?.let { id ->
        vm.wallets.firstOrNull { it.id == id }
    }

    if (vm.selectedWallet == null && vm.allChainAccounts.isEmpty()) {
        Onboarding(
            vm = vm,
            onImport = { importing = true },
            onManualAdd = { addingAddress = true },
            onCreateMultisig = { creating = true }
        )
    } else {
        BackHandler(enabled = openNetwork != null || openAddress != null) {
            when {
                openAddress != null -> openAddress = null
                detailWallet != null -> openWalletId = null
                openChainOps -> openChainOps = false
                else -> openNetworkKey = null
            }
        }
        val addressEntry = openAddress
        when {
            addressEntry != null -> BtcAddressDetailPage(
                vm,
                addressEntry.first,
                addressEntry.second
            ) { openAddress = null }
            detailWallet != null -> WalletDetailPage(vm, detailWallet) { openWalletId = null }
            openChainOps -> ChainOpsPage(vm) {
                vm.clearFocusedAccount()
                openChainOps = false
            }
            openNetwork != null -> NetworkWalletsPage(
                vm = vm,
                network = openNetwork,
                onBack = { openNetworkKey = null },
                onOpenWallet = { id ->
                    vm.selectWallet(id)
                    openChainOps = false
                    openWalletId = id
                },
                onOpenOps = { account ->
                    vm.focusAccount(account)
                    openWalletId = null
                    openChainOps = true
                },
                onOpenAddress = { openAddress = it },
                onAdd = { addingAddress = true },
                onCreate = { creating = true }
            )
            else -> NetworkCardsPage(
                vm = vm,
                onOpen = { network ->
                    vm.clearFocusedAccount()
                    vm.selectNetwork(network)
                    openWalletId = null
                    openChainOps = false
                    openNetworkKey = network.networkKey
                },
                onImport = { importing = true }
            )
        }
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
            initialNetwork = openNetwork,
            onCreateMultisig = { creating = true },
            onDismiss = { addingAddress = false }
        )
    }
    if (creating) {
        CreateWalletDialog(vm) { creating = false }
    }
    imported?.let { entries ->
        ImportNamesDialog(vm, entries, onDismiss = { imported = null })
    }
}

/** 二级页统一返回行：返回键 + 标题，可带右侧动作。 */
@Composable
private fun WatchBackHeader(
    title: String,
    onBack: () -> Unit,
    action: (@Composable () -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.watch_cd_back)
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        action?.invoke()
    }
}

/** 一级页：网络卡片列表（风格与冷端主页一致）。 */
@Composable
private fun NetworkCardsPage(
    vm: WatchViewModel,
    onOpen: (NetworkDescriptor) -> Unit,
    onImport: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            stringResource(R.string.watch_networks_title),
            subtitle = stringResource(R.string.watch_networks_subtitle)
        )
        if (vm.allChainAccounts.isNotEmpty() || vm.selectedWallet != null) {
            vm.totalUsdtValue()?.let { total ->
                GvCard(
                    padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.watch_total_value),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        StatusTag("USDT")
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.watch_total_estimate, total),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }
        }
        GvSecondaryButton(
            text = stringResource(R.string.watch_import_cold_wallet),
            onClick = onImport,
            icon = Icons.Outlined.QrCode2,
            modifier = Modifier.fillMaxWidth()
        )
        // 已导入地址/钱包的网络排在前面；组内保持目录顺序，与冷端一致。
        val availableKeys = remember(vm.allChainAccounts, vm.wallets) {
            vm.availableNetworks.map { it.networkKey }.toSet()
        }
        val networks = remember(availableKeys) {
            NetworkCatalog.all.sortedByDescending { it.networkKey in availableKeys }
        }
        networks.forEach { network ->
            val chainAccounts = remember(network.networkKey, availableKeys) {
                vm.accountsFor(network)
            }
            NetworkCardRow(
                network = network,
                detail = when {
                    network.networkKey !in availableKeys ->
                        stringResource(R.string.watch_network_empty)
                    network.chain == Chain.BTC ->
                        stringResource(
                            R.string.watch_network_count,
                            vm.wallets.size + chainAccounts.size
                        )
                    else ->
                        stringResource(R.string.watch_network_count, chainAccounts.size)
                }
            ) { onOpen(network) }
        }
    }
}

/** 单张网络卡片：图标 + 名称 + 概要 + 箭头。 */
@Composable
private fun NetworkCardRow(
    network: NetworkDescriptor,
    detail: String,
    onClick: () -> Unit
) {
    GvCard(
        onClick = onClick,
        padding = PaddingValues(16.dp),
        modifier = Modifier.height(76.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    NetworkIcon(network, networkIconRes(network), size = 26.dp)
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        network.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (network.hot) {
                        Text(
                            stringResource(R.string.watch_hot_network),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
                Text(
                    detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp).size(20.dp)
            )
        }
    }
}

/** 二级页：某网络下的钱包与地址列表（显示地址预览与余额）。 */
@Composable
private fun NetworkWalletsPage(
    vm: WatchViewModel,
    network: NetworkDescriptor,
    onBack: () -> Unit,
    onOpenWallet: (String) -> Unit,
    onOpenOps: (ChainAccount) -> Unit,
    onOpenAddress: (Pair<String, ChainAccount>) -> Unit,
    onAdd: () -> Unit,
    onCreate: () -> Unit
) {
    val chain = network.chain
    val accounts = vm.accountsFor(network)
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        WatchBackHeader(network.displayName, onBack)
        if (chain == Chain.BTC) {
            if (vm.wallets.isEmpty() && accounts.isEmpty()) {
                EmptyHint(stringResource(R.string.watch_empty_btc_wallet))
            }
            vm.wallets.forEach { wallet ->
                BtcWalletRow(vm, wallet) { onOpenWallet(wallet.id) }
            }
            if (accounts.isNotEmpty()) {
                SectionHeader(
                    stringResource(R.string.watch_seed_addresses),
                    subtitle = stringResource(R.string.watch_address_detail_hint)
                )
                accounts.forEach { (label, account) ->
                    ChainAccountCard(label, account, network = network) {
                        onOpenAddress(label to account)
                    }
                }
            }
            GvSecondaryButton(
                text = stringResource(R.string.watch_manual_add),
                onClick = onAdd,
                icon = Icons.Outlined.Add,
                modifier = Modifier.fillMaxWidth()
            )
            GvSecondaryButton(
                text = stringResource(R.string.watch_create_watch_wallet),
                onClick = onCreate,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            // 可查询链先加载链状态，列表页直接给出全部地址的余额合计。
            if (chain in watchTotalBalanceChains && accounts.isNotEmpty()) {
                LaunchedEffect(network.networkKey, accounts) {
                    vm.loadNetworkTotal(network)
                }
                ChainBalanceCard(
                    vm,
                    network,
                    showTotal = true
                )
            }
            if (accounts.isEmpty()) {
                EmptyHint(stringResource(R.string.watch_chain_not_exported, chain.displayName))
            } else {
                SectionHeader(
                    stringResource(R.string.watch_watch_addresses),
                    subtitle = stringResource(R.string.watch_ops_hint)
                )
                accounts.forEach { (label, account) ->
                    ChainAccountCard(label, account, network = network, onClick = { onOpenOps(account) })
                }
            }
            GvSecondaryButton(
                text = stringResource(R.string.watch_manual_add),
                onClick = onAdd,
                icon = Icons.Outlined.Add,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** BTC 观察钱包行：名称 + 类型标签 + 地址预览；当前已同步的钱包显示余额。 */
@Composable
private fun BtcWalletRow(
    vm: WatchViewModel,
    wallet: WatchWalletConfig,
    onClick: () -> Unit
) {
    val kind = when {
        wallet.isAddressOnly -> stringResource(R.string.watch_address_only_tag)
        wallet.isSingleSig -> stringResource(R.string.watch_single_sig_tag)
        else -> "${wallet.threshold}-of-${wallet.publicKeys.size}"
    }
    val preview = wallet.watchedAddress
        ?: wallet.chainAccounts.firstOrNull { it.chain == Chain.BTC }?.address
        ?: wallet.evmAddress
    GvCard(
        onClick = onClick,
        padding = PaddingValues(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        wallet.label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusTag(
                        kind,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                preview?.let {
                    Text(
                        shortAddress(it, 12, 8),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            if (wallet.id == vm.selectedId) {
                Text(
                    vm.balanceSat?.let(::formatBtcCompact) ?: "—",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/** 三级页（BTC）：钱包详情 = Hero + 概览/收款/发送/活动。 */
@Composable
private fun WalletDetailPage(
    vm: WatchViewModel,
    wallet: WatchWalletConfig,
    onBack: () -> Unit
) {
    var tab by remember(wallet.id) { mutableIntStateOf(0) }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        WatchBackHeader(wallet.label, onBack)
        WalletHero(vm, wallet)
        val btcSeedAccounts = wallet.chainAccounts.filter { it.chain == Chain.BTC }
        if (btcSeedAccounts.isNotEmpty()) {
            SectionHeader(stringResource(R.string.watch_seed_addresses))
            btcSeedAccounts.forEach { account ->
                ChainAccountCard(wallet.label, account)
            }
        }
        GvSegmented(
            options = listOf(
                stringResource(R.string.watch_tab_overview),
                stringResource(R.string.watch_tab_receive),
                stringResource(R.string.watch_tab_send),
                stringResource(R.string.watch_tab_activity)
            ),
            selected = tab,
            onSelect = { tab = it }
        )
        when (tab) {
            0 -> OverviewTab(vm)
            1 -> ReceiveTab(vm)
            2 -> SendTab(vm)
            else -> ActivityTab(vm)
        }
    }
}

/** 三级页（非 BTC 链）：链上操作面板（余额/转账/高级操作/交易记录）。 */
@Composable
private fun ChainOpsPage(vm: WatchViewModel, onBack: () -> Unit) {
    val network = vm.selectedNetwork
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        WatchBackHeader(network.displayName, onBack)
        ChainAccountPanel(vm)
    }
}

/** 三级页（BTC 独立地址）：与钱包详情同构的标签页；余额/收款/活动来自 Esplora 单地址查询。 */
@Composable
private fun BtcAddressDetailPage(
    vm: WatchViewModel,
    label: String,
    account: ChainAccount,
    onBack: () -> Unit
) {
    var tab by remember(account.address) { mutableIntStateOf(0) }
    var showQr by remember(account.address) { mutableStateOf(false) }
    LaunchedEffect(account.address) { vm.syncAddress(account.address) }
    DisposableEffect(account.address) {
        onDispose { vm.clearAddressSnapshot() }
    }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        WatchBackHeader(label, onBack)

        GvSegmented(
            options = listOf(
                stringResource(R.string.watch_tab_overview),
                stringResource(R.string.watch_tab_receive),
                stringResource(R.string.watch_tab_send),
                stringResource(R.string.watch_tab_activity)
            ),
            selected = tab,
            onSelect = { tab = it }
        )
        when (tab) {
            0 -> {
                GvCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.watch_onchain_balance),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        StatusTag("BTC")
                        IconButton(
                            onClick = { vm.syncAddress(account.address) },
                            enabled = !vm.addressSyncing,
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
                            vm.addressSyncing -> stringResource(R.string.watch_querying)
                            vm.addressBalanceSat != null ->
                                formatBtcCompact(vm.addressBalanceSat ?: 0L)
                            else -> "—"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    vm.addressUsdtValue()?.let { usdt ->
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(R.string.watch_usdt_estimate, usdt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                ChainAccountCard(label, account)
                GvBanner(stringResource(R.string.watch_address_readonly_hint))
            }
            1 -> {
                GvCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                stringResource(R.string.watch_current_receive_address),
                                style = MaterialTheme.typography.titleSmall
                            )
                            MonoText(account.address)
                        }
                        IconButton(onClick = { showQr = true }) {
                            Icon(
                                Icons.Outlined.QrCode2,
                                contentDescription = stringResource(R.string.watch_show_receive_qr),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                GvBanner(stringResource(R.string.watch_address_readonly_hint))
            }
            2 -> {
                GvBanner(stringResource(R.string.watch_address_send_hint))
                GvCard {
                    Text(
                        stringResource(R.string.watch_address_readonly_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                if (vm.addressTxs.isEmpty()) {
                    EmptyHint(stringResource(R.string.watch_activity_empty))
                } else {
                    SectionHeader(
                        stringResource(R.string.watch_tx_records),
                        subtitle = stringResource(R.string.watch_records_subtitle)
                    )
                    vm.addressTxs.forEach { tx -> TransactionCard(tx) }
                }
            }
        }
    }
    if (showQr) {
        QrImageDialog(
            stringResource(R.string.watch_chain_address, Chain.BTC.displayName),
            account.address
        ) { showQr = false }
    }
}

@Composable
private fun Onboarding(
    vm: WatchViewModel,
    onImport: () -> Unit,
    onManualAdd: () -> Unit,
    onCreateMultisig: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(20.dp))
        GvBrandMark(76.dp)
        Spacer(Modifier.height(2.dp))
        Text(
            stringResource(R.string.watch_onboarding_connect),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            stringResource(R.string.watch_onboarding_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        GvCard(Modifier.fillMaxWidth()) {
            OnboardingPoint(
                stringResource(R.string.watch_point_scan_title),
                stringResource(R.string.watch_point_scan_desc)
            )
            GvDivider(Modifier.padding(vertical = 12.dp))
            OnboardingPoint(
                stringResource(R.string.watch_point_watch_title),
                stringResource(R.string.watch_point_watch_desc)
            )
            GvDivider(Modifier.padding(vertical = 12.dp))
            OnboardingPoint(
                stringResource(R.string.watch_point_sign_title),
                stringResource(R.string.watch_point_sign_desc)
            )
        }
        GvPrimaryButton(
            text = stringResource(R.string.watch_import_cold_wallet),
            onClick = onImport,
            icon = Icons.Outlined.QrCode2,
            modifier = Modifier.fillMaxWidth()
        )
        GvSecondaryButton(
            text = stringResource(R.string.watch_manual_add),
            onClick = onManualAdd,
            icon = Icons.Outlined.Add,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun OnboardingPoint(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun WalletHero(vm: WatchViewModel, wallet: WatchWalletConfig) {
    GvHeroCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.watch_watch_wallet),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    wallet.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StatusTag(
                when {
                    wallet.isAddressOnly -> stringResource(R.string.watch_address_only_tag)
                    wallet.isSingleSig -> stringResource(R.string.watch_single_sig_tag)
                    else -> "${wallet.threshold}-of-${wallet.publicKeys.size}"
                },
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }

        Spacer(Modifier.height(18.dp))
        Text(
            stringResource(R.string.watch_available_balance),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                vm.balanceSat?.let { formatBtcCompact(it).removeSuffix(" BTC") } ?: "—",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "BTC",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        vm.usdtValue(Chain.BTC)?.let { usdt ->
            Text(
                stringResource(R.string.watch_usdt_estimate, usdt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            when {
                wallet.isAddressOnly ->
                    "${stringResource(R.string.watch_address_manual)} · " +
                        wallet.network.displayName(LocalContext.current)
                wallet.isSingleSig ->
                    "${wallet.addressType?.name.orEmpty()} · " +
                        wallet.network.displayName(LocalContext.current)
                else ->
                    "${wallet.scriptType.displayName(LocalContext.current)} · " +
                        wallet.network.displayName(LocalContext.current)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        wallet.evmAddress?.let { address ->
            Spacer(Modifier.height(10.dp))
            Text(
                "EVM ${shortAddress(address, 8, 6)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace
            )
        }

        Spacer(Modifier.height(18.dp))
        GvDivider()
        Spacer(Modifier.height(16.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GvPrimaryButton(
                text = if (vm.syncing) stringResource(R.string.watch_syncing) else stringResource(R.string.watch_sync),
                onClick = vm::sync,
                enabled = !vm.syncing,
                icon = Icons.Outlined.Sync,
                modifier = Modifier.weight(1f)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    vm.lastSynced?.let { formatTime(it, stringResource(R.string.watch_not_synced)) }
                        ?: stringResource(R.string.watch_not_synced),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    stringResource(R.string.watch_last_sync_time),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OverviewTab(vm: WatchViewModel) {
    val address = vm.receiveAddress
    var showQr by remember(address) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(stringResource(R.string.watch_tab_overview), subtitle = stringResource(R.string.watch_overview_subtitle))
        GvCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(R.string.watch_current_receive_address), style = MaterialTheme.typography.titleSmall)
                    MonoText(address ?: stringResource(R.string.watch_deriving_address))
                    Text(
                        if (vm.selectedWallet?.isAddressOnly == true) {
                            stringResource(R.string.watch_address_manual)
                        } else {
                            stringResource(R.string.watch_address_index_local, vm.receiveIndex)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { if (address != null) showQr = true }) {
                    Icon(
                        Icons.Outlined.QrCode2,
                        contentDescription = stringResource(R.string.watch_show_receive_qr),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            GvDivider()
            Spacer(Modifier.height(12.dp))
            GvKeyValue(stringResource(R.string.watch_onchain_balance), vm.balanceSat?.let(::formatBtcCompact) ?: "—")
            Spacer(Modifier.height(8.dp))
            GvKeyValue(
                stringResource(R.string.watch_tx_records),
                if (vm.balanceSat == null) "—" else stringResource(R.string.watch_tx_count, vm.transactions.size)
            )
            Spacer(Modifier.height(8.dp))
            GvKeyValue(
                stringResource(R.string.watch_suggested_fee_rate),
                vm.suggestedFeeRate?.let { "$it sat/vB" } ?: stringResource(R.string.watch_not_fetched)
            )
        }

        GvCard {
            Text(stringResource(R.string.watch_quick_actions), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GvPrimaryButton(
                    text = if (vm.syncing) stringResource(R.string.watch_syncing) else stringResource(R.string.watch_refresh),
                    onClick = vm::sync,
                    enabled = !vm.syncing,
                    icon = Icons.Outlined.Sync,
                    modifier = Modifier.weight(1f)
                )
                GvSecondaryButton(
                    text = stringResource(R.string.watch_fetch_fee_rate),
                    onClick = { vm.fetchFeeRate() },
                    icon = Icons.Outlined.Download,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showQr && address != null) {
        QrImageDialog(stringResource(R.string.watch_receive_qr_title, vm.receiveIndex), address) { showQr = false }
    }
}

@Composable
private fun ReceiveTab(vm: WatchViewModel) {
    val address = vm.receiveAddress
    val addressOnly = vm.selectedWallet?.isAddressOnly == true
    var showQr by remember(address) { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var copied by remember(address) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            stringResource(R.string.watch_tab_receive),
            subtitle = if (addressOnly) {
                stringResource(R.string.watch_address_manual)
            } else {
                stringResource(R.string.watch_receive_subtitle, vm.receiveIndex)
            }
        )
        GvCard {
            Text(
                if (addressOnly) {
                    stringResource(R.string.watch_address_manual)
                } else {
                    stringResource(R.string.watch_address_n, vm.receiveIndex)
                },
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Top) {
                MonoText(
                    address ?: stringResource(R.string.watch_deriving_address),
                    modifier = Modifier.weight(1f),
                    maxLines = 3
                )
                IconButton(
                    onClick = {
                        if (address != null) {
                            GvClipboard.copy(context, address)
                            copied = true
                        }
                    },
                    enabled = address != null
                ) {
                    Icon(
                        Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.watch_copy_address)
                    )
                }
            }
            if (copied) {
                Text(
                    stringResource(R.string.watch_address_copied),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(16.dp))
            GvDivider()
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GvPrimaryButton(
                    text = stringResource(R.string.watch_qr_code),
                    onClick = { showQr = true },
                    enabled = address != null,
                    icon = Icons.Outlined.QrCode2,
                    modifier = Modifier.weight(1f)
                )
                if (!addressOnly) {
                    GvSecondaryButton(
                        text = stringResource(R.string.watch_new_address),
                        onClick = vm::nextReceiveAddress,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        GvBanner(
            if (addressOnly) {
                stringResource(R.string.watch_address_only_banner)
            } else {
                stringResource(R.string.watch_receive_banner)
            }
        )
    }

    if (showQr && address != null) {
        QrImageDialog(stringResource(R.string.watch_receive_qr_title, vm.receiveIndex), address) { showQr = false }
    }
}

@Composable
private fun SendTab(vm: WatchViewModel) {
    var recipient by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var feeRate by remember(vm.selectedId, vm.esploraUrl) {
        mutableStateOf(vm.suggestedFeeRate?.toString().orEmpty())
    }
    val feeValid = BtcFeeRate.parse(feeRate) != null
    var showPsbt by remember { mutableStateOf(false) }
    var showBuilt by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var confirmBroadcast by remember { mutableStateOf(false) }
    val recipientInvalid = recipient.isNotBlank() &&
        !org.gapvault.core.btc.BtcAddressValidator.isValid(recipient)
    val parsedAmount = runCatching { java.math.BigDecimal(amount.trim()) }.getOrNull()
    val amountTooPrecise = parsedAmount != null &&
        parsedAmount.stripTrailingZeros().scale() > 8
    val canBuild = recipient.isNotBlank() && !recipientInvalid &&
        (UtxoRpc.parseUnits(amount) ?: 0L) > 0L && feeValid

    if (showBuilt) {
        AlertDialog(
            onDismissRequest = { showBuilt = false },
            title = { Text(stringResource(R.string.watch_tx_generated_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.watch_tx_generated_message, amount, recipient))
                    Text(
                        stringResource(R.string.watch_tx_generated_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },            confirmButton = {
                Button(onClick = {
                    showBuilt = false
                    showPsbt = true
                }) { Text(stringResource(R.string.watch_show_qr)) }
            },
            dismissButton = {
                TextButton(onClick = { showBuilt = false }) {
                    Text(stringResource(R.string.watch_close))
                }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(stringResource(R.string.watch_tab_send), subtitle = stringResource(R.string.watch_send_subtitle))
        GvCard {
            Text(stringResource(R.string.watch_tx_params), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(12.dp))
            QrInputField(
                value = recipient,
                onValueChange = { recipient = it },
                label = stringResource(R.string.watch_recipient_address),
                modifier = Modifier.fillMaxWidth()
            )
            if (recipientInvalid) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.watch_recipient_invalid),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                label = { Text(stringResource(R.string.watch_amount_btc)) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = KeyboardType.Decimal
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (amountTooPrecise) stringResource(R.string.watch_amount_too_precise)
                else vm.balanceSat?.let { stringResource(R.string.watch_btc_available, UtxoRpc.formatUnits(it)) }
                    ?: stringResource(R.string.watch_not_synced),
                style = MaterialTheme.typography.labelSmall,
                color = if (amountTooPrecise) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = feeRate,
                    onValueChange = { feeRate = it },
                    isError = feeRate.isNotEmpty() && !feeValid,
                    label = { Text(stringResource(R.string.watch_fee_rate)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number
                    ),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { vm.fetchFeeRate { feeRate = it.toString() } }) {
                    Text(stringResource(R.string.watch_suggested_fee_rate))
                }
            }
            if (!feeValid) {
                Text(
                    stringResource(R.string.watch_invalid_btc_fee_rate),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (feeRate.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(14.dp))
            GvPrimaryButton(
                text = stringResource(R.string.watch_build_psbt),
                onClick = {
                    vm.buildPsbt(recipient, amount, feeRate) { ok ->
                        if (ok) showBuilt = true
                    }
                },
                enabled = canBuild && !vm.busy,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.watch_change_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        vm.mergeNotice?.let { notice ->
            GvBanner(notice)
        }

        if (vm.unsignedPsbt != null) {
            GvCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.watch_unsigned_psbt),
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
                MonoText(vm.unsignedPsbt.orEmpty(), maxLines = 2)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GvPrimaryButton(
                        text = stringResource(R.string.watch_show_qr),
                        onClick = { showPsbt = true },
                        icon = Icons.Outlined.QrCode2,
                        modifier = Modifier.weight(1f)
                    )
                    GvSecondaryButton(
                        text = stringResource(R.string.watch_scan_signature),
                        onClick = { scanning = true },
                        icon = Icons.Outlined.Download,
                        modifier = Modifier.weight(1f)
                    )
                }
                TextButton(onClick = vm::resetTransaction) { Text(stringResource(R.string.watch_clear_psbt)) }
            }
        }

        if (vm.txHex != null) {
            GvCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.watch_sign_complete),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    StatusTag(
                        stringResource(R.string.watch_signed),
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                vm.txid?.let {
                    Spacer(Modifier.height(8.dp))
                    GvKeyValue(stringResource(R.string.watch_tx_id), shortTxid(it), mono = true)
                }
                Spacer(Modifier.height(8.dp))
                MonoText(vm.txHex.orEmpty(), maxLines = 3)
                Spacer(Modifier.height(14.dp))
                GvPrimaryButton(
                    text = stringResource(R.string.watch_broadcast),
                    onClick = { confirmBroadcast = true },
                    enabled = !vm.busy,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showPsbt) {
        vm.unsignedPsbt?.let { psbt ->
            AlertDialog(
                onDismissRequest = { showPsbt = false },
                title = { Text(stringResource(R.string.watch_unsigned_psbt)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AnimatedQr(psbt)
                        Text(
                            stringResource(R.string.watch_psbt_dialog_hint),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { showPsbt = false }) { Text(stringResource(R.string.watch_close)) } }
            )
        }
    }

    if (scanning) {
        PsbtScanDialog(onDismiss = { scanning = false }) { signed ->
            scanning = false
            vm.mergeSigned(signed) { }
        }
    }

    if (confirmBroadcast) {
        AlertDialog(
            onDismissRequest = { confirmBroadcast = false },
            icon = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
            title = { Text(stringResource(R.string.watch_broadcast)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(
                            R.string.watch_broadcast_recap,
                            amount,
                            if (recipient.length > 22) {
                                recipient.take(10) + "…" + recipient.takeLast(8)
                            } else {
                                recipient
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(stringResource(R.string.watch_broadcast_warning))
                }
            },
            confirmButton = {
                Button(onClick = {
                    confirmBroadcast = false
                    vm.broadcast { }
                }) { Text(stringResource(R.string.watch_confirm_broadcast)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBroadcast = false }) { Text(stringResource(R.string.watch_cancel)) }
            }
        )
    }
}

@Composable
private fun ActivityTab(vm: WatchViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(stringResource(R.string.watch_tab_activity), subtitle = stringResource(R.string.watch_activity_subtitle))
        if (vm.transactions.isEmpty()) {
            EmptyHint(stringResource(if (vm.balanceSat == null) R.string.watch_not_synced else R.string.watch_empty_tx))
        }
        vm.transactions.asReversed().forEach { tx ->
            TransactionCard(tx)
        }
    }
}

@Composable
private fun TransactionCard(tx: WatchTx) {
    val incoming = tx.receivedSat > tx.sentSat
    val amount = if (incoming) tx.receivedSat - tx.sentSat else tx.sentSat - tx.receivedSat

    GvCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (incoming) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        if (incoming) stringResource(R.string.watch_tx_in) else stringResource(R.string.watch_tx_out),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (incoming) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    (if (incoming) "+" else "-") + formatBtcCompact(amount),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (incoming) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                MonoText(shortTxid(tx.txid))
                Text(
                    formatTime(tx.timestamp, stringResource(R.string.watch_not_synced)) + if (tx.height != null) stringResource(R.string.watch_block_height, tx.height) else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusTag(
                if (tx.height != null) stringResource(R.string.watch_confirmed) else stringResource(R.string.watch_unconfirmed),
                container = if (tx.height != null) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer
                },
                content = if (tx.height != null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onTertiaryContainer
                }
            )
        }
    }
}
