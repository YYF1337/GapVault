package org.gapvault.view.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.gapvault.view.R
import org.gapvault.core.chain.Chain
import org.gapvault.core.network.NetworkCatalog
import org.gapvault.core.dapp.DappEnvelope
import org.gapvault.core.dapp.DappRequest
import org.gapvault.core.ton.connect.TonConnectLinks
import org.gapvault.view.dapp.TonConnectManager
import org.gapvault.core.dapp.DappRisk
import org.gapvault.core.dapp.DappSignature
import org.gapvault.core.ur.TextUrDecoder
import org.gapvault.shared.ui.AnimatedQr
import org.gapvault.shared.ui.EmptyHint
import org.gapvault.shared.ui.GvCard
import org.gapvault.shared.ui.GvDivider
import org.gapvault.shared.ui.GvPrimaryButton
import org.gapvault.shared.ui.GvSecondaryButton
import org.gapvault.shared.ui.QrScanner
import org.gapvault.shared.ui.SectionHeader
import org.gapvault.shared.ui.StatusTag
import org.gapvault.view.WatchViewModel
import java.util.concurrent.atomic.AtomicBoolean

/** 观察端 dApp 请求入口。 */
@Composable
internal fun DappHome(vm: WatchViewModel) {
    var scanning by remember { mutableStateOf(false) }
    var forwarding by remember { mutableStateOf<DappRequest?>(null) }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SectionHeader(stringResource(R.string.watch_dapp), subtitle = stringResource(R.string.watch_dapp_subtitle))

        WalletConnectCard(vm, onConnect = { scanning = true })
        TonConnectCard(vm)

        GvCard {
            Text(stringResource(R.string.watch_scan_protocol), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            ProtocolRow("TON Connect", "Tonkeeper", "TON")
            GvDivider(Modifier.padding(vertical = 10.dp))
            ProtocolRow("TronLink", "TronLink", "TRON")
            GvDivider(Modifier.padding(vertical = 10.dp))
            ProtocolRow("Keeper", "Keeper", "Waves")
        }

        GvPrimaryButton(
            text = stringResource(R.string.watch_scan_request),
            onClick = { scanning = true },
            icon = Icons.Outlined.QrCodeScanner,
            modifier = Modifier.fillMaxWidth()
        )

        vm.dappSignature?.let { signature ->
            DappSignatureCard(signature, onDismiss = vm::clearDappSignature)
        }

        SectionHeader(
            stringResource(R.string.watch_pending),
            subtitle = stringResource(R.string.watch_pending_subtitle),
            action = { StatusTag("${vm.dappRequests.size}") }
        )

        if (vm.dappRequests.isEmpty()) {
            EmptyHint(stringResource(R.string.watch_dapp_empty))
        } else {
            vm.dappRequests.forEach { request ->
                DappCard(request, onClick = { vm.selectDapp(request) })
            }
        }
    }

    if (scanning) {
        DappScanDialog(
            onDismiss = { scanning = false },
            onDecoded = { raw ->
                when {
                    raw.startsWith("GVT1") ->
                        vm.importTronSigned(raw.removePrefix("GVT1")) { ok -> if (ok) scanning = false }
                    DappEnvelope.isSignature(raw) ->
                        vm.importDappSignature(raw) { ok -> if (ok) scanning = false }
                    raw.startsWith("wc:", ignoreCase = true) ->
                        vm.pairWalletConnect(raw) { ok -> if (ok) scanning = false }
                    TonConnectLinks.isTonConnect(raw) ->
                        vm.connectTon(raw) { ok -> if (ok) scanning = false }
                    else -> vm.importDappRequest(raw) { ok -> if (ok) scanning = false }
                }
            }
        )
    }

    vm.wcProposal?.let { proposal ->
        WcProposalDialog(vm, proposal)
    }

    vm.tonProposal?.let { proposal ->
        TonProposalDialog(vm, proposal)
    }

    vm.selectedDapp?.let { request ->
        DappDetailDialog(
            request = request,
            onForward = { forwarding = request },
            onDelete = { vm.removeDapp(request) },
            onDismiss = { vm.selectDapp(null) }
        )
    }

    forwarding?.let { request ->
        AlertDialog(
            onDismissRequest = { forwarding = null },
            title = { Text(stringResource(R.string.watch_forward_cold)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.watch_forward_cold_desc),
                        style = MaterialTheme.typography.bodySmall
                    )
                    AnimatedQr(vm.beginDappForward(request))
                }
            },
            confirmButton = {
                TextButton(onClick = { forwarding = null }) { Text(stringResource(R.string.watch_close)) }
            }
        )
    }
}

@Composable
private fun WalletConnectCard(vm: WatchViewModel, onConnect: () -> Unit) {
    GvCard {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("WalletConnect v2", style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.watch_wc_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val tag = when (vm.wcStatus) {
                org.gapvault.view.dapp.WalletConnectManager.Status.READY -> stringResource(R.string.watch_wc_connected)
                org.gapvault.view.dapp.WalletConnectManager.Status.CONNECTING -> stringResource(R.string.watch_wc_connecting)
                org.gapvault.view.dapp.WalletConnectManager.Status.ERROR -> stringResource(R.string.watch_wc_error)
                else -> stringResource(R.string.watch_wc_disconnected)
            }
            StatusTag(
                tag,
                container = if (vm.wcStatus == org.gapvault.view.dapp.WalletConnectManager.Status.ERROR) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                content = if (vm.wcStatus == org.gapvault.view.dapp.WalletConnectManager.Status.ERROR) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        Spacer(Modifier.height(10.dp))
        if (vm.wcSessions.isEmpty()) {
            Text(
                stringResource(R.string.watch_no_wc_session),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            vm.wcSessions.forEach { session ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(session.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            session.chains.joinToString { ref ->
                                if (ref.startsWith("tron:")) {
                                    "TRON"
                                } else {
                                    val chainId = ref.removePrefix("eip155:").toLongOrNull()
                                    NetworkCatalog.all
                                        .firstOrNull { it.evmChainId == chainId }?.displayName ?: ref
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { vm.disconnectWalletConnect(session.topic) }) {
                        Text(stringResource(R.string.watch_disconnect))
                    }
                }
            }
        }
        vm.wcStatusDetail?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(12.dp))
        GvPrimaryButton(
            text = stringResource(R.string.watch_connect_wc),
            onClick = onConnect,
            enabled = vm.wcStatus == org.gapvault.view.dapp.WalletConnectManager.Status.READY,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun WcProposalDialog(vm: WatchViewModel, proposal: com.walletconnect.web3.wallet.client.Wallet.Model.SessionProposal) {
    // dApp 只用 optionalNamespaces 时 required 为空，回落到可选链，避免「Chains:」空白。
    val requiredEvm = proposal.requiredNamespaces["eip155"]?.chains.orEmpty()
    val optionalEvm = proposal.optionalNamespaces["eip155"]?.chains.orEmpty()
    val requiredTron = proposal.requiredNamespaces["tron"]?.chains.orEmpty()
    val optionalTron = proposal.optionalNamespaces["tron"]?.chains.orEmpty()
    val evmChains = requiredEvm.ifEmpty { optionalEvm }
    val tronChains = requiredTron.ifEmpty { optionalTron }
    val chains = evmChains + tronChains
    val needsEvm = requiredEvm.isNotEmpty() ||
        (proposal.requiredNamespaces.isEmpty() && optionalEvm.isNotEmpty())
    val needsTron = requiredTron.isNotEmpty() ||
        (proposal.requiredNamespaces.isEmpty() && optionalTron.isNotEmpty())
    val wallet = vm.selectedWallet?.takeIf { it.evmAddress != null }
        ?: vm.wallets.firstOrNull { it.evmAddress != null }
    val tronAddress = vm.walletConnectTronAddress()
    val evmReady = !needsEvm || wallet?.evmAddress != null
    val tronReady = !needsTron || tronAddress != null
    AlertDialog(
        onDismissRequest = vm::rejectWalletConnect,
        title = { Text(stringResource(R.string.watch_connect_name, proposal.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    proposal.url,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(
                        R.string.watch_chains_label,
                        chains.joinToString { ref ->
                            when {
                                ref.startsWith("tron:") -> "TRON"
                                else -> ref.removePrefix("eip155:")
                            }
                        }
                    )
                )
                if (needsEvm) {
                    Text(
                        stringResource(
                            R.string.watch_account_label,
                            wallet?.evmAddress ?: stringResource(R.string.watch_no_evm_address)
                        ),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (needsTron) {
                    Text(
                        stringResource(
                            R.string.watch_account_label,
                            tronAddress ?: stringResource(R.string.wvm_no_tron_account)
                        ),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (!evmReady) {
                    // 没有 EVM 账户时批准必然失败；直接给出原因，避免用户点了没反应。
                    Text(
                        stringResource(R.string.wvm_reexport_for_evm),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (!tronReady) {
                    Text(
                        stringResource(R.string.wvm_no_tron_account),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (vm.wcProposalBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(
                onClick = vm::approveWalletConnect,
                enabled = !vm.wcProposalBusy && evmReady && tronReady
            ) { Text(stringResource(R.string.watch_approve)) }
        },
        dismissButton = {
            TextButton(onClick = vm::rejectWalletConnect) { Text(stringResource(R.string.watch_reject)) }
        }
    )
}

@Composable
private fun TonConnectCard(vm: WatchViewModel) {
    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("TON Connect", style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.watch_tc_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusTag("${vm.tonSessions.size}")
        }
        Spacer(Modifier.height(10.dp))
        if (vm.tonSessions.isEmpty()) {
            Text(
                stringResource(R.string.watch_no_tc_session),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            vm.tonSessions.forEach { session ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(session.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            session.address,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = { vm.disconnectTon(session.id) }) {
                        Text(stringResource(R.string.watch_disconnect))
                    }
                }
            }
        }
    }
}

@Composable
private fun TonProposalDialog(vm: WatchViewModel, proposal: TonConnectManager.Proposal) {
    val account = vm.accountsFor(Chain.TON).firstOrNull()?.second
    // TON Connect 需要账户公钥来推导 v4r2 地址与 stateInit；缺失时批准必然失败。
    val canApprove = !account?.publicKeyHex.isNullOrBlank()
    AlertDialog(
        onDismissRequest = vm::rejectTonConnect,
        title = { Text(stringResource(R.string.watch_connect_name, proposal.manifest.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    proposal.manifest.host,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(R.string.watch_tc_manifest_label, proposal.manifest.url),
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    stringResource(
                        R.string.watch_account_label,
                        account?.address ?: stringResource(R.string.wvm_no_ton_account)
                    ),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall
                )
                if (account == null) {
                    Text(
                        stringResource(R.string.wvm_no_ton_account),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (!canApprove) {
                    // 旧版本导入的账户没有公钥；提示重新导出，而不是让批准静默失败。
                    Text(
                        stringResource(R.string.wvm_ton_missing_pubkey),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (proposal.link.requestsProof) {
                    Text(
                        stringResource(R.string.watch_tc_proof_warning),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (vm.tonProposalBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(
                onClick = vm::approveTonConnect,
                enabled = !vm.tonProposalBusy && canApprove
            ) { Text(stringResource(R.string.watch_approve)) }
        },
        dismissButton = {
            TextButton(onClick = vm::rejectTonConnect) { Text(stringResource(R.string.watch_reject)) }
        }
    )
}

@Composable
private fun ProtocolRow(name: String, wallets: String, chain: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            Text(
                wallets,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        StatusTag(chain)
    }
}

@Composable
private fun DappCard(request: DappRequest, onClick: () -> Unit) {
    val blocking = request.blockingRisks.isNotEmpty()
    GvCard(onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(request.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    request.origin ?: stringResource(R.string.watch_unknown_source),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (blocking) {
                StatusTag(
                    stringResource(R.string.watch_forbidden_sign),
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer
                )
            } else if (request.requiresAcknowledgment) {
                StatusTag(
                    stringResource(R.string.watch_risk_count, request.risks.size),
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
        request.amount?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusTag(request.chainName)
            StatusTag(request.rawMethod)
            if (request.raw.contains("\"wcTopic\"")) {
                StatusTag("WalletConnect")
            }
        }
    }
}

@Composable
private fun DappDetailDialog(
    request: DappRequest,
    onForward: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(request.title) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "${request.chainName} · ${request.origin ?: stringResource(R.string.watch_unknown_source)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                request.fields.forEach { field ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            field.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            field.value,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = if (field.mono) FontFamily.Monospace else null,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                }

                if (request.risks.isNotEmpty()) {
                    HorizontalDivider()
                    request.risks.forEach { risk ->
                        RiskLine(risk)
                    }
                }

                HorizontalDivider()
                Text(stringResource(R.string.watch_raw_request), style = MaterialTheme.typography.labelMedium)
                SelectionContainer {
                    Text(
                        request.raw,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.heightIn(max = 120.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
        },
        confirmButton = {
            if (request.canSign) {
                Button(onClick = onForward) { Text(stringResource(R.string.watch_forward_cold)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.watch_close)) }
            }
        },
        dismissButton = {
            Row {
                if (request.risks.isNotEmpty()) {
                    Text(
                        stringResource(R.string.watch_has_risks),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                TextButton(onClick = onDelete) { Text(stringResource(R.string.watch_delete)) }
            }
        }
    )
}

@Composable
private fun RiskLine(risk: DappRisk) {
    Column {
        Text(
            risk.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error
        )
        Text(
            risk.detail,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DappSignatureCard(signature: DappSignature, onDismiss: () -> Unit) {
    GvCard {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.watch_signature_result),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            StatusTag(
                signature.chain,
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer
            )
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.watch_clear)) }
        }
        Text(
            signature.method,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(
            signature.address,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace
        )
        Spacer(Modifier.height(6.dp))
        SelectionContainer {
            Text(
                signature.signature,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.heightIn(max = 120.dp)
                    .verticalScroll(rememberScrollState())
            )
        }
    }
}

/** 全屏扫码，支持 WalletConnect、GVD1、JSON 与 UR；可粘贴作为备选。 */
@Composable
private fun FullScreenScanDialog(
    title: String,
    onDismiss: () -> Unit,
    onRaw: (String) -> Unit
) {
    var pasted by remember { mutableStateOf("") }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.watch_cancel))
                    }
                }
                Surface(
                    Modifier.weight(1f).fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    QrScanner(Modifier.fillMaxSize(), onRaw)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = pasted,
                        onValueChange = { pasted = it },
                        label = { Text(stringResource(R.string.watch_scan_paste)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val text = pasted.trim()
                            if (text.isNotEmpty()) onRaw(text)
                        },
                        enabled = pasted.isNotBlank()
                    ) { Text(stringResource(R.string.watch_scan_apply)) }
                }
            }
        }
    }
}

/** 扫描单帧 JSON、GVD1 文本或通用文本 UR。 */
@Composable
private fun DappScanDialog(onDismiss: () -> Unit, onDecoded: (String) -> Unit) {
    val decoder = remember { TextUrDecoder() }
    val delivered = remember { AtomicBoolean(false) }

    FullScreenScanDialog(
        title = stringResource(R.string.watch_scan_dapp_request),
        onDismiss = onDismiss
    ) { raw ->
        if (delivered.get()) return@FullScreenScanDialog
        val text = raw.trim()
        val payload = when {
            text.startsWith("UR:", ignoreCase = true) -> runCatching {
                decoder.receive(text)
            }.getOrNull()
            text.startsWith("GVD1") ||
                text.startsWith("GVT1") ||
                text.startsWith("GVS1") ||
                text.startsWith("{") ||
                text.startsWith("wc:") ||
                text.startsWith("tc:", ignoreCase = true) ||
                text.startsWith("tonconnect:", ignoreCase = true) -> text
            else -> null
        }
        if (payload != null && delivered.compareAndSet(false, true)) {
            onDecoded(payload.trim())
        }
    }
}
