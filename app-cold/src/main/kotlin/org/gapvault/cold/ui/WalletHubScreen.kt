package org.gapvault.cold.ui

import org.gapvault.shared.ui.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.gapvault.cold.ColdViewModel
import org.gapvault.cold.R
import org.gapvault.cold.auth.SensitiveAction
import org.gapvault.cold.vault.ADDRESS_KIND_RECEIVE
import org.gapvault.cold.vault.BackupType
import org.gapvault.cold.vault.SeedAccountEntry
import org.gapvault.cold.vault.SeedRecord
import org.gapvault.cold.vault.addressLabelKey
import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ImportedAccount
import org.gapvault.core.network.NetworkCatalog
import org.gapvault.core.network.NetworkDescriptor
import org.gapvault.core.vault.WalletProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** 网络图标；暂无图标的链使用文字回退。 */
private fun networkIconRes(network: NetworkDescriptor): Int = when {
    network.isEvm -> R.drawable.ic_chain_evm
    else -> when (network.chain) {
        Chain.BTC -> R.drawable.ic_chain_btc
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
        Chain.SUBSTRATE -> R.drawable.ic_chain_substrate
        Chain.CARDANO -> R.drawable.ic_chain_cardano
        Chain.SUI -> R.drawable.ic_chain_sui
        Chain.APTOS -> R.drawable.ic_chain_aptos
        Chain.CKB -> R.drawable.ic_chain_ckb
        Chain.FILECOIN -> R.drawable.ic_chain_fil
        Chain.NEAR -> R.drawable.ic_chain_near
        Chain.XMR -> R.drawable.ic_chain_monero
        else -> 0
    }
}

private enum class WalletKind(val labelRes: Int) {
    MNEMONIC(R.string.hubsc_kind_mnemonic),
    PRIVATE_KEY(R.string.hubsc_kind_privkey),
    BTC_MULTISIG(R.string.hubsc_kind_multisig),
    BTC_SINGLE_SIG(R.string.hubsc_kind_single_sig)
}

private data class WalletRef(
    val kind: WalletKind,
    val id: String,
    val chain: Chain?
)

/**
 * 钱包中心：网络 → 钱包 → 地址。
 *
 * 钱包与地址的名称、备注仅作为展示元数据，不参与派生或签名。
 */
@Composable
internal fun WalletHubScreen(vm: ColdViewModel) {
    val ctx = LocalContext.current
    var orderedKeys by remember { mutableStateOf(NetworkOrderStore.load(ctx)) }
    val networks = remember(orderedKeys) { NetworkCatalog.ordered(orderedKeys) }
    var network by remember { mutableStateOf<NetworkDescriptor?>(null) }
    var walletRef by remember { mutableStateOf<WalletRef?>(null) }
    var detailRef by remember { mutableStateOf<WalletRef?>(null) }
    var management by remember { mutableStateOf(false) }
    var records by remember { mutableStateOf(false) }

    if (management) {
        Column(Modifier.fillMaxSize()) {
            BackHeader(stringResource(R.string.hubsc_wallet_management_title)) { management = false }
            WalletScreen(vm)
        }
        return
    }
    if (records) {
        Column(Modifier.fillMaxSize()) {
            BackHeader(stringResource(R.string.hubsc_signing_records)) { records = false }
            RecordsScreen(vm)
        }
        return
    }
    detailRef?.let { ref ->
        WalletDetailScreen(
            vm = vm,
            ref = ref,
            onBack = { detailRef = null },
            onAddresses = {
                detailRef = null
                walletRef = ref
            },
            onDeleted = {
                detailRef = null
                walletRef = null
                vm.showMessage(ctx.getString(R.string.hubsc_wallet_deleted_msg))
            }
        )
        return
    }
    walletRef?.let { ref ->
        AddressSelectionScreen(vm, ref, onBack = { walletRef = null })
        return
    }

    network?.let { descriptor ->
        WalletListScreen(
            vm = vm,
            network = descriptor,
            networks = networks,
            onNetworkChange = { network = it },
            onBack = { network = null },
            onOpen = { walletRef = it },
            onDetail = { detailRef = it },
            onManage = { management = true }
        )
    } ?: NetworkListScreen(
        vm = vm,
        networks = networks,
        onSelect = { network = it },
        onReorder = { keys ->
            orderedKeys = keys
            NetworkOrderStore.save(ctx, keys)
        },
        onResetOrder = {
            NetworkOrderStore.reset(ctx)
            orderedKeys = NetworkOrderStore.load(ctx)
        },
        onManagement = { management = true },
        onRecords = { records = true }
    )
}

@Composable
private fun NetworkListScreen(
    vm: ColdViewModel,
    networks: List<NetworkDescriptor>,
    onSelect: (NetworkDescriptor) -> Unit,
    onReorder: (List<String>) -> Unit,
    onResetOrder: () -> Unit,
    onManagement: () -> Unit,
    onRecords: () -> Unit
) {
    val density = LocalDensity.current
    val rowHeight = 86.dp
    val rowHeightPx = with(density) { rowHeight.toPx() }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            stringResource(R.string.hubsc_wallets),
            subtitle = stringResource(R.string.hubsc_flow_hint)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GvSecondaryButton(
                text = stringResource(R.string.hubsc_wallet_management_title),
                onClick = onManagement,
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.hubsc_signing_records),
                onClick = onRecords,
                modifier = Modifier.weight(1f)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.hubsc_network_reorder_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onResetOrder) {
                Text(stringResource(R.string.hubsc_network_reset_order))
            }
        }
        networks.forEachIndexed { index, network ->
            val count = walletCount(vm, network)
            val canSign = network.supportsSigning
            val dragging = draggingKey == network.networkKey
            GvCard(
                onClick = { onSelect(network) },
                padding = PaddingValues(16.dp),
                modifier = Modifier
                    .height(rowHeight)
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                    .pointerInput(network.networkKey, networks) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggingKey = network.networkKey
                                dragOffset = 0f
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                            },
                            onDragEnd = {
                                val steps = (dragOffset / rowHeightPx).roundToInt()
                                val target = (index + steps).coerceIn(0, networks.lastIndex)
                                if (target != index) {
                                    val reordered = networks.map { it.networkKey }.toMutableList()
                                    val key = reordered.removeAt(index)
                                    reordered.add(target, key)
                                    onReorder(reordered)
                                }
                                draggingKey = null
                                dragOffset = 0f
                            },
                            onDragCancel = {
                                draggingKey = null
                                dragOffset = 0f
                            }
                        )
                    }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            NetworkIcon(network, 26.dp)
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
                                    stringResource(R.string.hubsc_hot_network),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                            }
                        }
                        Text(
                            when {
                                network.chain == Chain.BTC ->
                                    stringResource(R.string.hubsc_count_multisig_wallets, count)
                                network.chain.derivable ->
                                    stringResource(R.string.hubsc_count_available_wallets, count)
                                else ->
                                    stringResource(R.string.hubsc_count_privkey_wallets, count)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusTag(
                        if (canSign) {
                            stringResource(R.string.hubsc_can_sign)
                        } else {
                            stringResource(R.string.hubsc_read_only)
                        },
                        container = if (canSign) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        content = if (canSign) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Icon(
                        Icons.Outlined.DragHandle,
                        contentDescription = stringResource(R.string.hubsc_network_reorder_hint),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp).size(20.dp)
                    )
                }
            }
        }
        Text(
            stringResource(R.string.hubsc_disclaimer_network),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun walletCount(vm: ColdViewModel, network: NetworkDescriptor): Int {
    if (network.chain == Chain.BTC) return vm.wallets.size + vm.singleSigWallets.size
    val seeds = if (network.chain.derivable) {
        vm.seeds.count { network.networkKey !in vm.hiddenNetworks(it.id) }
    } else {
        0
    }
    return seeds + vm.importedKeys.count { it.account.chain == network.chain }
}

@Composable
private fun WalletListScreen(
    vm: ColdViewModel,
    network: NetworkDescriptor,
    networks: List<NetworkDescriptor>,
    onNetworkChange: (NetworkDescriptor) -> Unit,
    onBack: () -> Unit,
    onOpen: (WalletRef) -> Unit,
    onDetail: (WalletRef) -> Unit,
    onManage: () -> Unit
) {
    var editing by remember { mutableStateOf<WalletRef?>(null) }
    var creatingSingleSig by remember { mutableStateOf(false) }
    var creatingMultisig by remember { mutableStateOf(false) }
    var query by remember(network) { mutableStateOf("") }
    val walletRefs = remember(vm.seeds, vm.importedKeys, vm.wallets, network) {
        val chain = network.chain
        if (chain == Chain.BTC) {
            vm.wallets.map { WalletRef(WalletKind.BTC_MULTISIG, it.id, null) } +
                vm.singleSigWallets.map { WalletRef(WalletKind.BTC_SINGLE_SIG, it.id, null) }
        } else {
            buildList {
                if (chain.derivable) {
                    vm.seeds
                        .filter { network.networkKey !in vm.hiddenNetworks(it.id) }
                        .forEach { add(WalletRef(WalletKind.MNEMONIC, it.id, chain)) }
                }
                vm.importedKeys.filter { it.account.chain == chain }.forEach {
                    add(WalletRef(WalletKind.PRIVATE_KEY, it.id, chain))
                }
            }
        }
    }
    // 以 (kind, id) 记录选中钱包；网络切换或列表变化时校正，避免跳回第一项。
    var selectedKey by remember(network) {
        mutableStateOf(walletRefs.firstOrNull()?.let { it.kind to it.id })
    }
    LaunchedEffect(walletRefs) {
        if (selectedKey == null) {
            selectedKey = walletRefs.firstOrNull()?.let { it.kind to it.id }
        } else if (walletRefs.none { it.kind to it.id == selectedKey }) {
            selectedKey = walletRefs.firstOrNull()?.let { it.kind to it.id }
        }
    }
    val selectedRef = walletRefs.firstOrNull { it.kind to it.id == selectedKey }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BackHeader(stringResource(R.string.hubsc_select_wallet)) { onBack() }
        // 顶端网络选择：与观察端 ChainSelector 同布局（图标 + 名称 + 下拉）。
        NetworkSelectorDropdown(networks, network, onNetworkChange)
        // 钱包选择：与观察端 WalletSelector 同布局（横向 chips，选中高亮）。
        if (walletRefs.isEmpty()) {
            EmptyHint(stringResource(R.string.hubsc_empty_wallets))
            GvSecondaryButton(
                text = stringResource(R.string.hubsc_open_management),
                onClick = onManage,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            if (walletRefs.size > 4) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(24) },
                    label = { Text(stringResource(R.string.hubsc_search_wallets)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            val visibleRefs = walletRefs.filter { ref ->
                query.isBlank() ||
                    walletMetadata(vm, ref)?.first?.contains(query.trim(), ignoreCase = true) == true
            }
            if (visibleRefs.isEmpty()) {
                EmptyHint(stringResource(R.string.hubsc_search_no_match))
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                visibleRefs.forEach { ref ->
                    val name = walletMetadata(vm, ref)?.first ?: return@forEach
                    GvChip(
                        text = name,
                        selected = selectedKey == (ref.kind to ref.id),
                        onClick = { selectedKey = ref.kind to ref.id }
                    )
                }
            }
        }
        selectedRef?.let { ref ->
            val meta = walletMetadata(vm, ref)
            if (meta != null) {
                val kindLabel = stringResource(ref.kind.labelRes)
                val addressCount = walletAddressCount(vm, ref)
                GvHeroCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                meta.first,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                meta.second.ifBlank { kindLabel },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusTag(
                            kindLabel,
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.hubsc_count_addresses_short, addressCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    GvDivider()
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GvPrimaryButton(
                            text = stringResource(R.string.hubsc_select_address),
                            onClick = { onOpen(ref) },
                            modifier = Modifier.weight(1f)
                        )
                        GvSecondaryButton(
                            text = stringResource(R.string.hubsc_wallet_detail),
                            onClick = { onDetail(ref) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        // 多签与单签创建仅在网络为 BTC 时显示。
        if (network.chain == Chain.BTC) {
            GvPrimaryButton(
                text = stringResource(R.string.walletsc_create_multisig_wallet),
                onClick = { creatingMultisig = true },
                enabled = vm.seeds.isNotEmpty(),
                icon = Icons.Outlined.Add,
                modifier = Modifier.fillMaxWidth()
            )
            GvSecondaryButton(
                text = stringResource(R.string.hubsc_create_single_sig),
                onClick = { creatingSingleSig = true },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (creatingSingleSig) {
        SingleSigCreateDialog(
            vm = vm,
            onDismiss = { creatingSingleSig = false }
        )
    }
    if (creatingMultisig) {
        WalletWizardDialog(
            vm = vm,
            onDismiss = { creatingMultisig = false }
        )
    }

    editing?.let { ref ->
        val meta = walletMetadata(vm, ref)
        if (meta != null) {
            MetadataDialog(
            title = stringResource(R.string.hubsc_edit_wallet_info),
            initialName = meta.first,
            initialNote = meta.second,
            onDismiss = { editing = null },
                onSave = { name, note ->
                    saveWalletMetadata(vm, ref, name, note)
                    editing = null
                }
            )
        }
    }
}

/** 顶端网络选择下拉；布局与观察端 ChainSelector 一致。 */
@Composable
private fun NetworkSelectorDropdown(
    networks: List<NetworkDescriptor>,
    network: NetworkDescriptor,
    onSelect: (NetworkDescriptor) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            val icon = networkIconRes(network)
            if (icon != 0) {
                Image(
                    painter = painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    contentScale = ContentScale.Fit
                )
                Spacer(Modifier.width(8.dp))
            }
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
                            val icon = networkIconRes(item)
                            if (icon != 0) {
                                Image(
                                    painter = painterResource(icon),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    contentScale = ContentScale.Fit
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Text("${item.displayName} (${item.symbol})")
                        }
                    },
                    onClick = {
                        onSelect(item)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun SingleSigCreateDialog(vm: ColdViewModel, onDismiss: () -> Unit) {
    var label by remember { mutableStateOf("") }
    var seedId by remember { mutableStateOf(vm.seeds.firstOrNull()?.id) }
    var addressType by remember { mutableStateOf(BtcAddressType.NATIVE_SEGWIT) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hubsc_create_single_sig)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(64) },
                    label = { Text(stringResource(R.string.hubsc_single_sig_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.hubsc_select_seed),
                    style = MaterialTheme.typography.labelMedium
                )
                if (vm.seeds.isEmpty()) {
                    Text(
                        stringResource(R.string.hubsc_no_seed_for_single_sig),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        vm.seeds.forEach { seed ->
                            FilterChip(
                                selected = seedId == seed.id,
                                onClick = { seedId = seed.id },
                                label = { Text(seed.label) }
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.hubsc_address_type),
                    style = MaterialTheme.typography.labelMedium
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BtcAddressType.values().forEach { type ->
                        FilterChip(
                            selected = addressType == type,
                            onClick = { addressType = type },
                            label = { Text(addressTypeLabel(type)) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = seedId != null,
                onClick = {
                    val id = seedId ?: return@TextButton
                    vm.createSingleSigWallet(label, id, addressType) { ok ->
                        if (ok) onDismiss()
                    }
                }
            ) { Text(stringResource(R.string.hubsc_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.hubsc_cancel)) }
        }
    )
}

@Composable
private fun addressTypeLabel(type: BtcAddressType): String = stringResource(
    when (type) {
        BtcAddressType.LEGACY -> R.string.hubsc_btc_legacy
        BtcAddressType.NESTED_SEGWIT -> R.string.hubsc_btc_nested_segwit
        BtcAddressType.NATIVE_SEGWIT -> R.string.hubsc_btc_native_segwit
        BtcAddressType.TAPROOT -> R.string.hubsc_btc_taproot
    }
)

@Composable
private fun AddressSelectionScreen(
    vm: ColdViewModel,
    ref: WalletRef,
    onBack: () -> Unit
) {
    var editingSeedAccount by remember { mutableStateOf<SeedAccountEntry?>(null) }
    var editingBtcIndex by remember { mutableStateOf<Int?>(null) }
    var editingSingleSigIndex by remember { mutableStateOf<Int?>(null) }
    var editingKey by remember { mutableStateOf<ImportedAccount?>(null) }
    var selectedAddress by remember(ref) { mutableStateOf<String?>(null) }
    var qr by remember { mutableStateOf<Pair<String, String>?>(null) }
    var adding by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val meta = walletMetadata(vm, ref)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BackHeader(stringResource(R.string.hubsc_select_address)) { onBack() }
        if (meta == null) {
            EmptyHint(stringResource(R.string.hubsc_wallet_record_missing))
            return@Column
        }
        GvCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(meta.first, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(ref.kind.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (meta.second.isNotBlank()) {
                        Text(
                            meta.second,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusTag(
                    stringResource(
                        R.string.hubsc_count_addresses_short,
                        walletAddressCount(vm, ref)
                    )
                )
            }
        }

        when (ref.kind) {
            WalletKind.MNEMONIC -> {
                val seed = vm.seeds.firstOrNull { it.id == ref.id }
                val chain = ref.chain
                if (seed == null || chain == null) {
                    EmptyHint(stringResource(R.string.hubsc_seed_record_missing))
                } else {
                    val entries = vm.seedAccountsFor(seed.id, chain)
                    if (entries.isEmpty()) {
                        EmptyHint(
                            stringResource(R.string.hubsc_empty_addresses, chain.displayName)
                        )
                    }
                    val effectiveSelection = selectedAddress ?: entries.firstOrNull()?.address
                    entries.forEach { entry ->
                        AddressRow(
                            name = entry.label.ifBlank {
                                stringResource(R.string.hubsc_address_n, entry.index)
                            },
                            address = entry.address,
                            note = entry.note,
                            selected = effectiveSelection == entry.address,
                            onClick = { selectedAddress = entry.address },
                            onEdit = { editingSeedAccount = entry },
                            onQr = {
                                qr = ctx.getString(
                                    R.string.hubsc_qr_address_title,
                                    entry.index,
                                    chain.displayName
                                ) to entry.address
                            }
                        )
                    }
                    AddAddressButton(
                        enabled = !adding && !vm.busy,
                        adding = adding,
                        hint = stringResource(
                            R.string.hubsc_derive_next_hint,
                            chain.displayName
                        )
                    ) {
                        adding = true
                        vm.addSeedAccount(seed.id, chain) { entry ->
                            adding = false
                            if (entry != null) {
                                selectedAddress = entry.address
                                editingSeedAccount = entry
                            }
                        }
                    }
                }
            }
            WalletKind.PRIVATE_KEY -> {
                val entry = vm.importedKeys.firstOrNull { it.id == ref.id }
                if (entry == null) {
                    EmptyHint(stringResource(R.string.hubsc_privkey_record_missing))
                } else {
                    AddressRow(
                        name = entry.label,
                        address = entry.account.address,
                        note = vm.keyNote(entry.id),
                        selected = (selectedAddress ?: entry.account.address) ==
                            entry.account.address,
                        onClick = { selectedAddress = entry.account.address },
                        onEdit = { editingKey = entry },
                        onQr = { qr = entry.label to entry.account.address }
                    )
                    Text(
                        stringResource(R.string.hubsc_privkey_single_address),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            WalletKind.BTC_MULTISIG -> {
                val profile = vm.wallets.firstOrNull { it.id == ref.id }
                if (profile == null) {
                    EmptyHint(stringResource(R.string.hubsc_multisig_record_missing))
                } else {
                    val count = vm.btcAddressCount(profile.id)
                    val firstAddress = vm.walletAddress(
                        profile,
                        ADDRESS_KIND_RECEIVE,
                        0
                    )?.address
                    val effectiveSelection = selectedAddress ?: firstAddress
                    repeat(count) { index ->
                        val entry = vm.walletAddress(profile, ADDRESS_KIND_RECEIVE, index)
                        if (entry != null) {
                            val name = vm.addressLabels[
                                addressLabelKey(profile.id, ADDRESS_KIND_RECEIVE, index)
                            ].orEmpty().ifBlank {
                                stringResource(R.string.hubsc_receive_address_n, index)
                            }
                            AddressRow(
                                name = name,
                                address = entry.address,
                                note = vm.addressNote(
                                    profile.id,
                                    ADDRESS_KIND_RECEIVE,
                                    index
                                ),
                                selected = effectiveSelection == entry.address,
                                onClick = { selectedAddress = entry.address },
                                onEdit = { editingBtcIndex = index },
                                onQr = { qr = name to entry.address }
                            )
                        }
                    }
                    AddAddressButton(
                        enabled = !vm.busy,
                        adding = false,
                        hint = stringResource(R.string.hubsc_derive_next_receive)
                    ) {
                        vm.addBtcAddress(profile.id)
                    }
                }
            }
            WalletKind.BTC_SINGLE_SIG -> {
                val profile = vm.singleSigWallets.firstOrNull { it.id == ref.id }
                if (profile == null) {
                    EmptyHint(stringResource(R.string.hubsc_single_sig_record_missing))
                } else {
                    val count = vm.singleSigAddressCount(profile.id)
                    val firstAddress = vm.singleSigReceiveAddress(profile, 0)
                    val effectiveSelection = selectedAddress ?: firstAddress
                    repeat(count) { index ->
                        val address = vm.singleSigReceiveAddress(profile, index)
                        if (address != null) {
                            val name = vm.addressLabels[
                                addressLabelKey(profile.id, ADDRESS_KIND_RECEIVE, index)
                            ].orEmpty().ifBlank {
                                stringResource(R.string.hubsc_receive_address_n, index)
                            }
                            AddressRow(
                                name = name,
                                address = address,
                                note = vm.addressNote(
                                    profile.id,
                                    ADDRESS_KIND_RECEIVE,
                                    index
                                ),
                                selected = effectiveSelection == address,
                                onClick = { selectedAddress = address },
                                onEdit = { editingSingleSigIndex = index },
                                onQr = { qr = name to address }
                            )
                        }
                    }
                    AddAddressButton(
                        enabled = !vm.busy,
                        adding = false,
                        hint = stringResource(R.string.hubsc_derive_next_receive)
                    ) {
                        vm.addSingleSigAddress(profile.id)
                    }
                }
            }
        }
    }

    editingSeedAccount?.let { entry ->
        MetadataDialog(
            title = stringResource(R.string.hubsc_edit_address_info),
            initialName = entry.label,
            initialNote = entry.note,
            onDismiss = { editingSeedAccount = null },
            onSave = { name, note ->
                vm.renameSeedAccount(entry.seedId, entry.chain, entry.index, name, note)
                editingSeedAccount = null
            }
        )
    }
    editingKey?.let { entry ->
        MetadataDialog(
            title = stringResource(R.string.hubsc_edit_privkey_info),
            initialName = entry.label,
            initialNote = vm.keyNote(entry.id),
            onDismiss = { editingKey = null },
            onSave = { name, note ->
                vm.renamePrivateKey(entry.id, name, note) { }
                editingKey = null
            }
        )
    }
    val btcProfile = vm.wallets.firstOrNull { it.id == ref.id }
    editingBtcIndex?.let { index ->
        if (btcProfile != null) {
            val key = addressLabelKey(btcProfile.id, ADDRESS_KIND_RECEIVE, index)
            MetadataDialog(
                title = stringResource(R.string.hubsc_edit_address_info),
                initialName = vm.addressLabels[key].orEmpty(),
                initialNote = vm.addressNote(btcProfile.id, ADDRESS_KIND_RECEIVE, index),
                onDismiss = { editingBtcIndex = null },
                onSave = { name, note ->
                    vm.renameAddress(
                        btcProfile.id,
                        ADDRESS_KIND_RECEIVE,
                        index,
                        name,
                        note
                    )
                    editingBtcIndex = null
                }
            )
        }
    }
    val singleSigProfile = vm.singleSigWallets.firstOrNull { it.id == ref.id }
    editingSingleSigIndex?.let { index ->
        if (singleSigProfile != null) {
            val key = addressLabelKey(singleSigProfile.id, ADDRESS_KIND_RECEIVE, index)
            MetadataDialog(
                title = stringResource(R.string.hubsc_edit_address_info),
                initialName = vm.addressLabels[key].orEmpty(),
                initialNote = vm.addressNote(singleSigProfile.id, ADDRESS_KIND_RECEIVE, index),
                onDismiss = { editingSingleSigIndex = null },
                onSave = { name, note ->
                    vm.renameSingleSigAddress(singleSigProfile.id, index, name, note)
                    editingSingleSigIndex = null
                }
            )
        }
    }
    qr?.let { (title, data) ->
        QrDataDialog(title = title, data = data, onDismiss = { qr = null })
    }
}

@Composable
private fun AddressRow(
    name: String,
    address: String,
    note: String,
    selected: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onQr: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    IconButton(onClick = onEdit, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.hubsc_cd_edit_address),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    address,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (note.isNotBlank()) {
                    Text(
                        note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = onQr, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Outlined.QrCode2,
                    contentDescription = stringResource(R.string.hubsc_cd_show_qr),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun AddAddressButton(
    enabled: Boolean,
    adding: Boolean,
    hint: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth().height(88.dp)
    ) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (adding) {
                        stringResource(R.string.hubsc_deriving)
                    } else {
                        stringResource(R.string.hubsc_add_address)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WalletDetailScreen(
    vm: ColdViewModel,
    ref: WalletRef,
    onBack: () -> Unit,
    onAddresses: () -> Unit,
    onDeleted: () -> Unit
) {
    val ctx = LocalContext.current
    val meta = walletMetadata(vm, ref)
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteGate by remember { mutableStateOf(false) }
    var seedExport by remember { mutableStateOf(false) }
    var keyExport by remember { mutableStateOf(false) }
    var viewKeyExport by remember { mutableStateOf(false) }
    var viewKeySecret by remember { mutableStateOf<String?>(null) }
    var subaddressOpen by remember { mutableStateOf(false) }
    var subaddressQr by remember { mutableStateOf<Pair<String, String>?>(null) }
    var keyQr by remember { mutableStateOf<String?>(null) }
    var revealedSeed by remember { mutableStateOf<RevealedSeed?>(null) }
    var keySecret by remember { mutableStateOf<String?>(null) }
    var descriptorQr by remember { mutableStateOf<Pair<String, String>?>(null) }
    val seed = vm.seeds.firstOrNull { it.id == ref.id }
    val key = vm.importedKeys.firstOrNull { it.id == ref.id }
    val profile = vm.wallets.firstOrNull { it.id == ref.id }
    val singleSig = vm.singleSigWallets.firstOrNull { it.id == ref.id }
    val deleteAction = when (ref.kind) {
        WalletKind.MNEMONIC -> SensitiveAction.DELETE_SEED
        WalletKind.PRIVATE_KEY -> SensitiveAction.DELETE_PRIVATE_KEY
        WalletKind.BTC_MULTISIG -> SensitiveAction.DELETE_WALLET
        WalletKind.BTC_SINGLE_SIG -> SensitiveAction.DELETE_WALLET
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BackHeader(stringResource(R.string.hubsc_wallet_detail)) { onBack() }
        if (meta == null) {
            EmptyHint(stringResource(R.string.hubsc_wallet_record_missing))
            return@Column
        }
        GvCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(meta.first, style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = { editing = true }) {
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.hubsc_edit_name_note),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (meta.second.isNotBlank()) {
                Text(
                    meta.second,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
            GvKeyValue(stringResource(R.string.hubsc_type), stringResource(ref.kind.labelRes))
            GvKeyValue(
                stringResource(R.string.hubsc_created_at),
                formatTimestamp(walletCreatedAt(vm, ref), stringResource(R.string.hubsc_unknown))
            )
            GvKeyValue(
                stringResource(R.string.hubsc_managed_addresses),
                stringResource(R.string.hubsc_count_n, walletAddressCount(vm, ref))
            )
            GvKeyValue(
                stringResource(R.string.hubsc_networks),
                walletNetworks(
                    vm,
                    ref,
                    stringResource(R.string.hubsc_all_derivable_chains),
                    stringResource(R.string.hubsc_unknown)
                )
            )
        }

        if (key != null) {
            GvCard {
                Text(
                    stringResource(R.string.hubsc_receive_address),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(8.dp))
                MonoText(key.account.address, maxLines = 3)
                Spacer(Modifier.height(10.dp))
                GvSecondaryButton(
                    text = stringResource(R.string.wallet_qr),
                    onClick = { keyQr = key.account.address },
                    icon = Icons.Outlined.QrCode2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        SectionHeader(stringResource(R.string.hubsc_actions))
        if (seed != null || profile != null || singleSig != null) {
            GvSecondaryButton(
                text = stringResource(R.string.hubsc_view_addresses),
                onClick = onAddresses,
                icon = Icons.Outlined.QrCode2,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (seed != null) {
            GvPrimaryButton(
                text = stringResource(R.string.hubsc_export_seed),
                onClick = { seedExport = true },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (key != null) {
            GvPrimaryButton(
                text = if (key.account.chain == Chain.XMR) {
                    stringResource(R.string.hubsc_export_monero_words)
                } else {
                    stringResource(R.string.hubsc_export_privkey)
                },
                onClick = { keyExport = true },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (key != null && key.account.chain == Chain.XMR) {
            GvSecondaryButton(
                text = stringResource(R.string.setsc_monero_viewkey),
                onClick = { viewKeyExport = true },
                modifier = Modifier.fillMaxWidth()
            )
            GvSecondaryButton(
                text = stringResource(R.string.hubsc_monero_subaddress),
                onClick = { subaddressOpen = true },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (profile != null) {
            GvSecondaryButton(
                text = stringResource(R.string.hubsc_view_descriptor),
                onClick = {
                    descriptorQr = ctx.getString(R.string.hubsc_receive_descriptor) to
                        profile.descriptor().receive()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (singleSig != null) {
            GvSecondaryButton(
                text = stringResource(R.string.hubsc_view_descriptor),
                onClick = {
                    descriptorQr = ctx.getString(R.string.hubsc_receive_descriptor) to
                        singleSig.receiveDescriptor
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        GvSecondaryButton(
            text = stringResource(R.string.hubsc_edit_name_note),
            onClick = { editing = true },
            modifier = Modifier.fillMaxWidth()
        )

        SectionHeader(stringResource(R.string.hubsc_danger_zone))
        GvSecondaryButton(
            text = stringResource(R.string.hubsc_delete_wallet),
            onClick = { deleting = true },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            when (ref.kind) {
                WalletKind.MNEMONIC ->
                    stringResource(R.string.hubsc_delete_warning_seed)
                WalletKind.PRIVATE_KEY ->
                    stringResource(R.string.hubsc_delete_warning_privkey)
                WalletKind.BTC_MULTISIG ->
                    stringResource(R.string.hubsc_delete_warning_multisig)
                WalletKind.BTC_SINGLE_SIG ->
                    stringResource(R.string.hubsc_delete_warning_single_sig)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error
        )
    }

    if (editing && meta != null) {
        MetadataDialog(
            title = stringResource(R.string.hubsc_edit_wallet_info),
            initialName = meta.first,
            initialNote = meta.second,
            onDismiss = { editing = false },
            onSave = { name, note ->
                saveWalletMetadata(vm, ref, name, note)
                editing = false
            }
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.hubsc_delete_wallet)) },
            text = {
                Text(
                    stringResource(
                        R.string.hubsc_delete_confirm,
                        meta?.first.orEmpty()
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    deleteGate = true
                }) { Text(stringResource(R.string.hubsc_confirm_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.hubsc_cancel)) }
            }
        )
    }
    if (deleteGate) {
        SensitiveActionGate(
            title = stringResource(R.string.hubsc_delete_wallet),
            vm = vm,
            action = deleteAction,
            onDismiss = { deleteGate = false },
            onAuthorized = { grant ->
                if (grant != null) {
                    val done: (Boolean) -> Unit = { ok -> if (ok) onDeleted() }
                    when (ref.kind) {
                        WalletKind.MNEMONIC -> vm.deleteSeed(ref.id, grant, done)
                        WalletKind.PRIVATE_KEY -> vm.deletePrivateKey(ref.id, grant, done)
                        WalletKind.BTC_MULTISIG -> vm.deleteWallet(ref.id, grant, done)
                        WalletKind.BTC_SINGLE_SIG -> vm.deleteSingleSigWallet(ref.id, grant, done)
                    }
                }
                deleteGate = false
            }
        )
    }
    if (seedExport && seed != null) {
        SensitiveActionGate(
            title = stringResource(R.string.hubsc_export_seed),
            vm = vm,
            action = SensitiveAction.EXPORT_SEED,
            onDismiss = { seedExport = false },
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
                seedExport = false
            }
        )
    }
    revealedSeed?.let {
        RevealedSeedDialog(it, onDismiss = { revealedSeed = null })
    }
    if (keyExport && key != null) {
        SensitiveActionGate(
            title = if (key.account.chain == Chain.XMR) {
                stringResource(R.string.hubsc_export_monero_words)
            } else {
                stringResource(R.string.hubsc_export_privkey)
            },
            vm = vm,
            action = SensitiveAction.EXPORT_PRIVATE_KEY,
            onDismiss = { keyExport = false },
            onAuthorized = { grant ->
                if (grant != null) {
                    keySecret = if (key.account.chain == Chain.XMR) {
                        vm.moneroBackupWords(key.id, grant)?.joinToString(" ")
                    } else {
                        vm.privateKeyBackup(key.id, grant)
                    }
                }
                keyExport = false
            }
        )
    }
    keySecret?.let { secret ->
        QrDataDialog(
            title = stringResource(R.string.hubsc_privkey_backup),
            data = secret,
            onDismiss = { keySecret = null },
            warning = stringResource(R.string.hubsc_privkey_warning)
        )
    }
    if (viewKeyExport && key != null) {
        SensitiveActionGate(
            title = stringResource(R.string.setsc_gate_monero_viewkey),
            vm = vm,
            action = SensitiveAction.EXPORT_PRIVATE_KEY,
            onDismiss = { viewKeyExport = false },
            onAuthorized = { grant ->
                if (grant != null) {
                    viewKeySecret = vm.moneroViewKey(key.id, grant)
                }
                viewKeyExport = false
            }
        )
    }
    viewKeySecret?.let { secret ->
        QrDataDialog(
            title = stringResource(R.string.setsc_monero_viewkey_title),
            data = secret,
            onDismiss = { viewKeySecret = null },
            warning = stringResource(R.string.setsc_monero_viewkey_warning)
        )
    }
    if (subaddressOpen && key != null) {
        MoneroSubaddressDialog(
            onDismiss = { subaddressOpen = false },
            onGenerated = { title, address ->
                subaddressOpen = false
                subaddressQr = title to address
            },
            derive = { major, minor -> vm.moneroSubaddress(key.id, major, minor) }
        )
    }
    subaddressQr?.let { (title, address) ->
        QrDataDialog(title = title, data = address, onDismiss = { subaddressQr = null }, allowCopy = true)
    }
    keyQr?.let { address ->
        QrDataDialog(
            title = stringResource(R.string.hubsc_receive_address),
            data = address,
            onDismiss = { keyQr = null },
            allowCopy = true
        )
    }
    descriptorQr?.let { (title, data) ->
        QrDataDialog(title = title, data = data, onDismiss = { descriptorQr = null })
    }
}

private fun walletMetadata(vm: ColdViewModel, ref: WalletRef): Pair<String, String>? =
    when (ref.kind) {
        WalletKind.MNEMONIC -> vm.seeds.firstOrNull { it.id == ref.id }
            ?.let { it.label to it.note }
        WalletKind.PRIVATE_KEY -> vm.importedKeys.firstOrNull { it.id == ref.id }
            ?.let { it.label to vm.keyNote(it.id) }
        WalletKind.BTC_MULTISIG -> vm.wallets.firstOrNull { it.id == ref.id }
            ?.let { it.label to it.note }
        WalletKind.BTC_SINGLE_SIG -> vm.singleSigWallets.firstOrNull { it.id == ref.id }
            ?.let { it.label to it.note }
    }

private fun saveWalletMetadata(vm: ColdViewModel, ref: WalletRef, name: String, note: String) {
    when (ref.kind) {
        WalletKind.MNEMONIC -> vm.renameSeed(ref.id, name, note)
        WalletKind.PRIVATE_KEY -> vm.renamePrivateKey(ref.id, name, note) { }
        WalletKind.BTC_MULTISIG -> vm.renameWalletProfile(ref.id, name, note)
        WalletKind.BTC_SINGLE_SIG -> vm.renameSingleSigWallet(ref.id, name, note)
    }
}

private fun walletCreatedAt(vm: ColdViewModel, ref: WalletRef): Long = when (ref.kind) {
    WalletKind.MNEMONIC -> vm.seeds.firstOrNull { it.id == ref.id }?.createdAt ?: 0L
    WalletKind.PRIVATE_KEY -> vm.keyCreatedAt(ref.id)
    WalletKind.BTC_MULTISIG -> vm.wallets.firstOrNull { it.id == ref.id }?.createdAt ?: 0L
    WalletKind.BTC_SINGLE_SIG -> vm.singleSigCreatedAt(ref.id)
}

private fun walletAddressCount(vm: ColdViewModel, ref: WalletRef): Int = when (ref.kind) {
    WalletKind.MNEMONIC -> ref.chain?.let { vm.seedAccountsFor(ref.id, it).size } ?: 0
    WalletKind.PRIVATE_KEY -> 1
    WalletKind.BTC_MULTISIG -> vm.btcAddressCount(ref.id)
    WalletKind.BTC_SINGLE_SIG -> vm.singleSigAddressCount(ref.id)
}

private fun walletNetworks(
    vm: ColdViewModel,
    ref: WalletRef,
    allChains: String,
    unknown: String
): String = when (ref.kind) {
    WalletKind.MNEMONIC -> allChains
    WalletKind.PRIVATE_KEY -> vm.importedKeys.firstOrNull { it.id == ref.id }
        ?.account?.chain?.displayName ?: unknown
    WalletKind.BTC_MULTISIG -> "Bitcoin"
    WalletKind.BTC_SINGLE_SIG -> "Bitcoin"
}

@Composable
private fun MetadataDialog(
    title: String,
    initialName: String,
    initialNote: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var note by remember(initialNote) { mutableStateOf(initialNote) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(64) },
                    label = { Text(stringResource(R.string.hubsc_label_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text(stringResource(R.string.hubsc_label_note)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.hubsc_disclaimer_metadata),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, note) }) { Text(stringResource(R.string.hubsc_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.hubsc_cancel)) } }
    )
}

@Composable
private fun BackHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.Outlined.ArrowBack, contentDescription = stringResource(R.string.hubsc_cd_back))
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun NetworkIcon(network: NetworkDescriptor, size: androidx.compose.ui.unit.Dp) {
    val iconRes = networkIconRes(network)
    if (iconRes != 0) {
        Image(
            painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(size),
            contentScale = ContentScale.Fit
        )
    } else {
        Text(
            network.symbol.take(3),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

private fun formatTimestamp(value: Long, unknown: String): String {
    if (value <= 0L) return unknown
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(value))
}

/**
 * Monero 子地址生成对话框。
 *
 * 只输出地址（公开信息），不展示任何密钥；索引限制在 0..100000，
 * 避免 BigInteger 曲线运算在大索引上拖慢界面。
 */
@Composable
private fun MoneroSubaddressDialog(
    onDismiss: () -> Unit,
    onGenerated: (String, String) -> Unit,
    derive: (Int, Int) -> String?
) {
    var major by remember { mutableStateOf(AppSettings.moneroSubMajor.toString()) }
    var minor by remember { mutableStateOf(AppSettings.moneroSubMinor.toString()) }
    var invalid by remember { mutableStateOf(false) }
    val onSubaddressLabel = stringResource(R.string.hubsc_monero_subaddress_title)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hubsc_monero_subaddress_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = major,
                        onValueChange = { major = it.filter(Char::isDigit).take(6) },
                        label = { Text(stringResource(R.string.hubsc_monero_subaddress_major)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = minor,
                        onValueChange = { minor = it.filter(Char::isDigit).take(6) },
                        label = { Text(stringResource(R.string.hubsc_monero_subaddress_minor)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    stringResource(R.string.hubsc_monero_subaddress_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (invalid) {
                    Text(
                        stringResource(R.string.hubsc_monero_subaddress_invalid),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val account = major.toIntOrNull()
                    val index = minor.toIntOrNull()
                    if (account == null || index == null ||
                        account !in 0..100_000 || index !in 0..100_000
                    ) {
                        invalid = true
                        return@TextButton
                    }
                    val address = derive(account, index)
                    if (address == null) {
                        invalid = true
                        return@TextButton
                    }
                    invalid = false
                    AppSettings.updateMoneroSubaddress(account, index)
                    onGenerated(
                        java.lang.String.format(
                            java.util.Locale.getDefault(),
                            "%s · %d / %d",
                            onSubaddressLabel,
                            account,
                            index
                        ),
                        address
                    )
                }
            ) { Text(stringResource(R.string.hubsc_monero_subaddress_generate)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.wallet_close)) }
        }
    )
}
