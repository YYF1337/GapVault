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

/**
 * 观察端能查询余额的链；其余链只能保存地址（HBAR、FIL、CKB、DOT、ADA 等）。
 * XMR 需要导入 view key 才能查余额，但仍属于可查询范围。
 */
private val watchBalanceChains = setOf(
    Chain.BTC, Chain.EVM, Chain.TRON, Chain.SOLANA, Chain.COSMOS, Chain.XRP,
    Chain.TON, Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC,
    Chain.NEAR, Chain.SUI, Chain.APTOS, Chain.XMR
)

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
            // 可查询链先加载链状态，列表页直接给出余额预览。
            if (chain in watchBalanceChains) {
                LaunchedEffect(network.networkKey) { vm.loadChain(chain) }
                ChainBalanceCard(vm, network)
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
                    formatBtcCompact(vm.balanceSat),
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
                formatBtcCompact(vm.balanceSat).removeSuffix(" BTC"),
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
            GvKeyValue(stringResource(R.string.watch_onchain_balance), formatBtcCompact(vm.balanceSat))
            Spacer(Modifier.height(8.dp))
            GvKeyValue(stringResource(R.string.watch_tx_records), stringResource(R.string.watch_tx_count, vm.transactions.size))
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
                    onClick = vm::fetchFeeRate,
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
    var feeRate by remember(vm.suggestedFeeRate) {
        mutableStateOf(vm.suggestedFeeRate.toString())
    }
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
        parsedAmount != null && parsedAmount.signum() > 0 && !amountTooPrecise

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
                else stringResource(R.string.watch_btc_available, UtxoRpc.formatUnits(vm.balanceSat)),
                style = MaterialTheme.typography.labelSmall,
                color = if (amountTooPrecise) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = feeRate,
                    onValueChange = { feeRate = it.filter(Char::isDigit).take(4) },
                    label = { Text(stringResource(R.string.watch_fee_rate)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number
                    ),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = vm::fetchFeeRate) { Text(stringResource(R.string.watch_suggested_fee_rate)) }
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
            EmptyHint(stringResource(R.string.watch_empty_tx))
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
                label = { Text("EVM JSON-RPC（可选）") },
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
private fun ImportWalletDialog(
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
private fun ManualAddressDialog(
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
private fun ImportNamesDialog(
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
private fun CreateWalletDialog(vm: WatchViewModel, onDismiss: () -> Unit) {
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

private fun chainIconRes(chain: Chain): Int? = when (chain) {
    Chain.BTC -> R.drawable.ic_chain_btc
    Chain.EVM -> R.drawable.ic_chain_evm
    Chain.TRON -> R.drawable.ic_chain_tron
    Chain.COSMOS -> R.drawable.ic_chain_cosmos
    Chain.XRP -> R.drawable.ic_chain_xrp
    Chain.FILECOIN -> R.drawable.ic_chain_fil
    Chain.CKB -> R.drawable.ic_chain_ckb
    Chain.SOLANA -> R.drawable.ic_chain_solana
    Chain.TON -> R.drawable.ic_chain_ton
    Chain.NEAR -> R.drawable.ic_chain_near
    Chain.SUI -> R.drawable.ic_chain_sui
    Chain.APTOS -> R.drawable.ic_chain_aptos
    Chain.CARDANO -> R.drawable.ic_chain_cardano
    Chain.SUBSTRATE -> R.drawable.ic_chain_substrate
    Chain.LTC -> R.drawable.ic_chain_litecoin
    Chain.DOGE -> R.drawable.ic_chain_dogecoin
    Chain.BCH -> R.drawable.ic_chain_bitcoincash
    Chain.ZEC -> R.drawable.ic_chain_zcash
    Chain.XLM -> R.drawable.ic_chain_stellar
    Chain.XMR -> R.drawable.ic_chain_monero
    else -> null
}

/** EVM 网络 → 专属图标（按 chainId）；与冷端同名函数保持同步。 */
private fun networkIconRes(network: NetworkDescriptor): Int? = when (network.evmChainId) {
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
private fun ChainAccountPanel(vm: WatchViewModel) {
    val network = vm.selectedNetwork
    val chain = network.chain
    val focused = vm.focusedAccount
    val accounts = vm.accountsFor(network).filter { entry ->
        focused == null || entry.second.address.equals(focused.address, ignoreCase = true)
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
private fun ChainAccountCard(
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
private fun ChainBalanceCard(vm: WatchViewModel, network: NetworkDescriptor) {
    val chain = network.chain
    val main = when (chain) {
        Chain.EVM -> EvmRpc.formatUnits(vm.evmBalance, 18) + " " + network.symbol
        Chain.TRON -> TronRpc.formatSun(vm.tronBalance) + " TRX"
        Chain.SOLANA -> SolanaRpc.formatUnits(vm.solanaBalance, 9) + " SOL"
        Chain.COSMOS -> CosmosRpc.formatUnits(vm.cosmosBalance, 6) + " ATOM"
        Chain.XRP -> XrpRpc.formatUnits(vm.xrpBalance, 6) + " XRP"
        Chain.TON -> TonRpc.formatUnits(vm.tonBalance, 9) + " TON"
        Chain.LTC -> UtxoRpc.formatUnits(vm.utxoBalance) + " LTC"
        Chain.DOGE -> UtxoRpc.formatUnits(vm.utxoBalance) + " DOGE"
        Chain.BCH -> UtxoRpc.formatUnits(vm.utxoBalance) + " BCH"
        Chain.ZEC -> UtxoRpc.formatUnits(vm.utxoBalance) + " ZEC"
        Chain.NEAR, Chain.SUI, Chain.APTOS ->
            SolanaRpc.formatUnits(
                vm.balanceFor(chain),
                AccountChainRpcSupport.decimals(chain)
            ) + " " + chain.symbol
        else -> ""
    }
    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.watch_onchain_balance),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            StatusTag(network.symbol)
            IconButton(
                onClick = {
                    vm.loadChain(chain)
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
            if (vm.chainLoading) stringResource(R.string.watch_querying) else main,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        vm.usdtValue(chain)?.let { usdt ->
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.watch_usdt_estimate, usdt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
    val hasKey = remember(keyVersion) { vm.hasMoneroViewKey() }
    var viewKey by remember { mutableStateOf("") }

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
    val amountDecimals = decimals.toIntOrNull() ?: if (chain == Chain.TRON) 6 else 18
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
            val available = when (chain) {
                Chain.EVM -> EvmRpc.formatUnits(vm.evmBalance, 18)
                Chain.TRON -> TronRpc.formatSun(vm.tronBalance)
                else -> null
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
    val state = vm.tronState

    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.watch_tron_resources), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = vm::refreshTron) { Text(stringResource(R.string.watch_refresh)) }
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

    vm.tronMultisig?.let { pending ->
        TronMultisigDialog(vm, pending)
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
