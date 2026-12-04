package org.gapvault.cold.ui

import org.gapvault.shared.ui.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.delay
import org.gapvault.cold.ColdViewModel
import org.gapvault.cold.R
import org.gapvault.cold.auth.AuthController
import org.gapvault.core.btc.PsbtReview
import org.gapvault.core.dapp.DappRecognition
import org.gapvault.core.dapp.DappRequest
import org.gapvault.core.monero.MoneroUnsignedReview
import org.gapvault.core.ur.SignQrDecoder
import org.gapvault.core.ur.SignQrPayload
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 统一签名页：扫描 BTC PSBT 或链上签名请求。
 *
 * 钱包与地址完全由请求内容自动匹配；匹配不唯一或无法确认时禁止签名。
 */
@Composable
internal fun SignScreen(vm: ColdViewModel) {
    var sessionId by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    var progress by remember(sessionId) { mutableDoubleStateOf(0.0) }
    var scannerError by remember { mutableStateOf<String?>(null) }
    var gate by remember { mutableStateOf(false) }
    var pendingAck by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    val decoder = remember(sessionId) { SignQrDecoder() }
    val delivered = remember(sessionId) { AtomicBoolean(false) }
    val ctx = LocalContext.current
    val activity = LocalContext.current as? FragmentActivity
    val auth = remember(activity) { activity?.let { AuthController(it) } }

    fun restart() {
        vm.resetTransaction()
        vm.resetDapp()
        vm.resetMonero()
        scanning = true
        progress = 0.0
        scannerError = null
        sessionId += 1
    }

    fun performSign(ack: Boolean) {
        gate = false
        when {
            vm.moneroReview != null -> vm.signMonero(ack)
            vm.dappRequest != null -> vm.signDapp(ack)
            vm.pendingPsbt != null && (vm.selectedSingleSig != null || vm.singleSigReview != null) ->
                vm.signSingleSigSelected(ack) { }
            vm.pendingPsbt != null -> vm.signSelected(ack) { }
        }
    }

    fun beginSignAuth(ack: Boolean) {
        pendingAck = ack
        val policy = vm.authPolicy
        when {
            policy.requireBiometric -> {
                if (auth?.isAvailable() != true) {
                    vm.showMessage(ctx.getString(R.string.signsc_biometric_unavailable))
                    return
                }
                vm.beginAuth()
                auth.authenticate(
                    title = ctx.getString(R.string.signsc_auth_title),
                    subtitle = ctx.getString(R.string.signsc_auth_subtitle),
                    onSuccess = { _ ->
                        vm.endAuth()
                        if (policy.requirePassword) gate = true else performSign(ack)
                    },
                    onFailure = {
                        vm.endAuth()
                        vm.showMessage(it)
                    }
                )
            }
            policy.requirePassword -> gate = true
            else -> performSign(ack)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            stringResource(R.string.signsc_title),
            subtitle = stringResource(R.string.signsc_subtitle)
        )

        when {
            vm.moneroSigned != null -> {
                SignedCard(
                    label = stringResource(R.string.signsc_monero_signed),
                    address = vm.moneroAddress.orEmpty(),
                    qr = vm.moneroSignedEnvelope().orEmpty(),
                    onNext = ::restart
                )
            }

            vm.moneroAddress != null || vm.moneroReview != null || vm.moneroError != null -> {
                MoneroReviewCard(
                    address = vm.moneroAddress,
                    review = vm.moneroReview,
                    error = vm.moneroError,
                    signing = vm.moneroSigning,
                    onSign = { ack -> beginSignAuth(ack) },
                    onCancel = ::restart
                )
            }

            vm.dappSigned != null -> {
                SignedCard(
                    label = "${vm.dappSigned!!.chain} · ${vm.dappSigned!!.method}",
                    address = vm.dappSigned!!.address,
                    qr = vm.dappSignatureEnvelope().orEmpty(),
                    onNext = ::restart
                )
            }

            vm.signedPsbt != null -> {
                SignedCard(
                    label = "Bitcoin PSBT",
                    address = vm.signingLabel(),
                    qr = vm.signedPsbt!!,
                    onNext = ::restart
                )
            }

            vm.dappRequest != null -> {
                DappReview(
                    vm = vm,
                    request = vm.dappRequest!!,
                    onSign = { ack -> beginSignAuth(ack) },
                    onCancel = ::restart
                )
            }

            vm.pendingPsbt != null -> {
                val activeReview = vm.review ?: vm.singleSigReview
                if (activeReview != null) {
                    ReviewCard(
                        review = activeReview,
                        walletLabel = vm.signingLabel(),
                        signing = vm.signing,
                        onSign = { risks -> beginSignAuth(risks) },
                        onCancel = ::restart
                    )
                } else {
                    PendingCard(
                        error = vm.reviewError,
                        onRetry = ::restart
                    )
                }
            }

            scanning -> ScannerCard(
                progress = progress,
                error = scannerError,
                onOpenScanner = { showScanner = true },
                onPart = { raw ->
                    if (delivered.get()) return@ScannerCard
                    val text = raw.trim()
                    if (text.startsWith("UR:", ignoreCase = true)) {
                        val payload = runCatching { decoder.receive(text) }.getOrElse {
                            scannerError = it.message ?: ctx.getString(R.string.signsc_ur_parse_failed)
                            null
                        }
                        progress = decoder.progress
                        if (payload != null && delivered.compareAndSet(false, true)) {
                            showScanner = false
                            scanning = false
                            when (payload) {
                                is SignQrPayload.Psbt -> vm.onPsbtDecoded(payload.base64)
                                is SignQrPayload.Text -> vm.onDappRaw(payload.value)
                            }
                        }
                    } else if (text.startsWith("GVD1") || text.startsWith("GVM1") || text.startsWith("{")) {
                        if (delivered.compareAndSet(false, true)) {
                            showScanner = false
                            scanning = false
                            progress = 1.0
                            vm.onDappRaw(text)
                        }
                    }
                }
            )

            else -> PendingCard(error = vm.message ?: stringResource(R.string.signsc_qr_unrecognized), onRetry = ::restart)
        }

        if (vm.signing || vm.dappSigning) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.signsc_signing), style = MaterialTheme.typography.bodySmall)
        }

        if (scanning && vm.pendingPsbt == null && vm.dappRequest == null) {
            GvBanner(stringResource(R.string.signsc_banner_auto_match))
        }
    }

    if (scanning && showScanner) {
        SignScanDialog(
            progress = progress,
            error = scannerError,
            onPart = { raw ->
                if (delivered.get()) return@SignScanDialog
                val text = raw.trim()
                if (text.startsWith("UR:", ignoreCase = true)) {
                    val payload = runCatching { decoder.receive(text) }.getOrElse {
                        scannerError = it.message ?: ctx.getString(R.string.signsc_ur_parse_failed)
                        null
                    }
                    progress = decoder.progress
                    if (payload != null && delivered.compareAndSet(false, true)) {
                        showScanner = false
                        scanning = false
                        when (payload) {
                            is SignQrPayload.Psbt -> vm.onPsbtDecoded(payload.base64)
                            is SignQrPayload.Text -> vm.onDappRaw(payload.value)
                        }
                    }
                } else if (text.startsWith("GVD1") || text.startsWith("GVM1") || text.startsWith("{")) {
                    if (delivered.compareAndSet(false, true)) {
                        showScanner = false
                        scanning = false
                        progress = 1.0
                        vm.onDappRaw(text)
                    }
                }
            },
            onDismiss = { showScanner = false }
        )
    }

    if (gate) {
        SensitiveActionGate(
            title = stringResource(R.string.signsc_auth_title),
            vm = vm,
            allowBiometric = false,
            hint = if (vm.authPolicy.requireBiometric) {
                stringResource(R.string.signsc_gate_hint_biometric_done)
            } else {
                stringResource(R.string.signsc_gate_hint_password)
            },
            onDismiss = { gate = false },
            onAuthorized = { performSign(pendingAck) }
        )
    }
}

@Composable
private fun ScannerCard(
    progress: Double,
    error: String?,
    onOpenScanner: () -> Unit,
    onPart: (String) -> Unit
) {
    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.signsc_waiting_scan),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            StatusTag("${(progress * 100).toInt()}%")
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.signsc_scan_support),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            GvBanner(it, error = true)
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { progress.toFloat() },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        GvPrimaryButton(
            text = stringResource(R.string.signsc_open_camera),
            onClick = onOpenScanner,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * 扫码对话框：相机预览放在独立窗口里。
 *
 * 主窗口内嵌 SurfaceView 在 MIUI 上会被合成到错误位置（盖住文字），对话框窗口则每次
 * 打开都重新定位，渲染可靠；对话框保持打开直到 UR 多帧拼接完成，进度实时刷新。
 */
@Composable
private fun SignScanDialog(
    progress: Double,
    error: String?,
    onPart: (String) -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            Column(Modifier.fillMaxSize().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.signsc_waiting_scan),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    StatusTag("${(progress * 100).toInt()}%")
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(org.gapvault.shared.ui.R.string.qr_cancel)
                        )
                    }
                }
                Text(
                    stringResource(R.string.signsc_scan_support),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress.toFloat() },
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    GvBanner(it, error = true)
                }
                Spacer(Modifier.height(16.dp))
                Surface(
                    Modifier.weight(1f).fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    QrScannerManual(
                        Modifier.fillMaxSize(),
                        onResult = onPart
                    )
                }
            }
        }
    }
}

@Composable
private fun PendingCard(error: String?, onRetry: () -> Unit) {
    GvCard {
        error?.let {
            GvBanner(it, error = true)
        } ?: run {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.signsc_reviewing), style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))
        GvSecondaryButton(
            text = stringResource(R.string.signsc_rescan),
            onClick = onRetry,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SignedCard(label: String, address: String, qr: String, onNext: () -> Unit) {
    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.signsc_signed_done),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            StatusTag(
                stringResource(R.string.signsc_signed_tag),
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (address.isNotBlank()) MonoText(address, maxLines = 2)
        Spacer(Modifier.height(12.dp))
        AnimatedQr(qr)
        Spacer(Modifier.height(12.dp))
        GvPrimaryButton(
            text = stringResource(R.string.signsc_next_scan),
            onClick = onNext,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun MoneroReviewCard(
    address: String?,
    review: MoneroUnsignedReview?,
    error: String?,
    signing: Boolean,
    onSign: (Boolean) -> Unit,
    onCancel: () -> Unit
) {
    var checked by remember(review) { mutableStateOf(false) }
    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.signsc_monero_label), style = MaterialTheme.typography.titleSmall)
                Text(
                    "Monero · XMR",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusTag(
                stringResource(R.string.signsc_pending_tag),
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        if (address != null) {
            Spacer(Modifier.height(8.dp))
            GvKeyValue(stringResource(R.string.signsc_monero_address), address, mono = true)
        }
        Spacer(Modifier.height(10.dp))
        GvDivider()
        Spacer(Modifier.height(10.dp))
        when {
            error != null -> GvBanner(error, error = true)
            review == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.signsc_reviewing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> review.txs.forEachIndexed { index, tx ->
                if (index > 0) {
                    Spacer(Modifier.height(10.dp))
                    GvDivider()
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    stringResource(R.string.signsc_monero_inputs, tx.inputs, tx.ringSize),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                GvKeyValue(stringResource(R.string.signsc_monero_fee), formatXmr(tx.fee))
                GvKeyValue(stringResource(R.string.signsc_monero_payment), formatXmr(tx.paymentTotal))
                if (tx.changeTotal > 0) {
                    GvKeyValue(stringResource(R.string.signsc_monero_change), formatXmr(tx.changeTotal))
                }
                if (tx.unlockTime > 0) {
                    Spacer(Modifier.height(6.dp))
                    GvBanner(
                        stringResource(R.string.signsc_monero_unlock, tx.unlockTime),
                        error = true
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.signsc_monero_destinations),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                tx.destinations.forEach { destination ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (destination.change) {
                                stringResource(R.string.signsc_monero_change)
                            } else {
                                destination.address
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f)
                        )
                        Text(formatXmr(destination.amount), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (review != null && error == null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = { checked = it })
                Text(
                    stringResource(R.string.signsc_monero_risk),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GvPrimaryButton(
                text = stringResource(R.string.signsc_sign_verified),
                onClick = { onSign(true) },
                enabled = checked && review != null && error == null && !signing,
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.signsc_cancel),
                onClick = onCancel,
                enabled = !signing
            )
        }
    }
}

private fun formatXmr(piconero: Long): String =
    java.math.BigDecimal.valueOf(piconero).movePointLeft(12).stripTrailingZeros().toPlainString() +
        " XMR"

@Composable
private fun DappReview(
    vm: ColdViewModel,
    request: DappRequest,
    onSign: (Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val matched = vm.dappAccount
    val blocked = vm.dappError != null || matched == null
    if (request.recognition == DappRecognition.UNKNOWN) {
        UnknownTransactionCard(
            request = request,
            matchedLabel = matched?.let { "${it.label} · ${it.address}" },
            matchError = vm.dappError,
            canSign = request.canSign && !blocked,
            signing = vm.dappSigning,
            onSign = { onSign(true) },
            onCancel = onCancel
        )
    } else {
        KnownTransactionCard(
            request = request,
            matchedLabel = matched?.let { "${it.label} · ${it.address}" },
            matchError = vm.dappError,
            matching = matched == null && vm.dappError == null,
            signing = vm.dappSigning,
            onSign = { onSign(it) },
            onCancel = onCancel
        )
    }
}

@Composable
private fun KnownTransactionCard(
    request: DappRequest,
    matchedLabel: String?,
    matchError: String?,
    matching: Boolean,
    signing: Boolean,
    onSign: (Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val risky = request.requiresAcknowledgment
    var countdown by remember(request) { mutableIntStateOf(if (risky) 10 else 0) }

    LaunchedEffect(request) {
        while (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
    }

    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(request.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${request.chainName} · ${request.origin ?: stringResource(R.string.signsc_unknown_origin)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusTag(
                if (!request.canSign) {
                    stringResource(R.string.signsc_blocked_tag)
                } else if (risky) {
                    stringResource(R.string.signsc_risky_tag)
                } else {
                    stringResource(R.string.signsc_pending_tag)
                },
                container = if (!request.canSign || risky) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                content = if (!request.canSign || risky) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
            )
        }

        Spacer(Modifier.height(10.dp))
        GvDivider()
        Spacer(Modifier.height(10.dp))
        request.fields.forEach { field ->
            Column(Modifier.padding(vertical = 3.dp)) {
                Text(
                    field.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    field.value,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = if (field.mono) FontFamily.Monospace else null
                )
            }
        }

        if (request.risks.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            request.risks.forEach { risk ->
                GvBanner("${risk.label}：${risk.detail}", error = true)
                Spacer(Modifier.height(6.dp))
            }
        }

        Spacer(Modifier.height(8.dp))
        GvDivider()
        Spacer(Modifier.height(8.dp))
        when {
            matching -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.signsc_matching),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            matchError != null -> GvBanner(matchError, error = true)
            matchedLabel != null -> {
                Text(
                    stringResource(R.string.signsc_matched_account),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(matchedLabel, style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (request.canSign) {
                GvPrimaryButton(
                    text = when {
                        countdown > 0 -> stringResource(R.string.signsc_risk_countdown, countdown)
                        risky -> stringResource(R.string.signsc_sign_ack_risk)
                        else -> stringResource(R.string.signsc_sign_verified)
                    },
                    onClick = { onSign(risky) },
                    enabled = countdown == 0 && !signing &&
                        matchedLabel != null && matchError == null,
                    modifier = Modifier.weight(1f)
                )
            }
            GvSecondaryButton(
                text = stringResource(R.string.signsc_cancel),
                onClick = onCancel,
                enabled = !signing
            )
        }
    }
}

@Composable
private fun UnknownTransactionCard(
    request: DappRequest,
    matchedLabel: String?,
    matchError: String?,
    canSign: Boolean,
    signing: Boolean,
    onSign: () -> Unit,
    onCancel: () -> Unit
) {
    var checked by remember(request) { mutableStateOf(false) }
    var expanded by remember(request) { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val data = request.rawData ?: request.raw

    GvCard {
        Text(
            stringResource(R.string.signsc_unknown_tx),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.signsc_unknown_tx_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(12.dp))
        GvDivider()
        Spacer(Modifier.height(10.dp))
        GvKeyValue(stringResource(R.string.signsc_network), request.chainName)
        GvKeyValue(stringResource(R.string.signsc_target_address), request.to ?: stringResource(R.string.signsc_unknown), mono = true)
        GvKeyValue(stringResource(R.string.signsc_tx_type), stringResource(R.string.signsc_unknown))
        GvKeyValue(stringResource(R.string.signsc_method), request.rawMethod, mono = true)

        Spacer(Modifier.height(8.dp))
        when {
            matchError != null -> GvBanner(matchError, error = true)
            matchedLabel != null -> {
                Text(
                    stringResource(R.string.signsc_matched_account),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(matchedLabel, style = MaterialTheme.typography.bodySmall)
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.signsc_matching), style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(12.dp))
        GvDivider()
        Spacer(Modifier.height(10.dp))
        Text(
            rawDataLabel(request),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        SelectionContainer {
            Text(
                if (expanded) data else preview(data),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth().heightIn(max = if (expanded) 240.dp else 120.dp)
                    .verticalScroll(rememberScrollState())
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.signsc_data_length, data.length),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.signsc_collapse_data else R.string.signsc_expand_data))
            }
            TextButton(onClick = { GvClipboard.copy(context, data) }) {
                Text(stringResource(R.string.signsc_copy_data))
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = checked,
                onCheckedChange = { checked = it }
            )
            Text(
                stringResource(R.string.signsc_risk_checkbox),
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (!request.canSign) {
            GvBanner(stringResource(R.string.signsc_cannot_sign), error = true)
        }

        Spacer(Modifier.height(10.dp))
        GvPrimaryButton(
            text = stringResource(R.string.signsc_continue_sign),
            onClick = onSign,
            enabled = checked && canSign && !signing,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        GvSecondaryButton(
            text = stringResource(R.string.signsc_cancel),
            onClick = onCancel,
            enabled = !signing,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun preview(data: String): String =
    if (data.length <= 320) data else data.take(320) + "…"

@Composable
private fun rawDataLabel(request: DappRequest): String = when {
    request.chainName.startsWith("EVM") ||
        request.chainId?.startsWith("eip155") == true ->
        stringResource(R.string.signsc_data_evm)
    request.chainName.startsWith("TRON") -> stringResource(R.string.signsc_data_tron)
    request.chainName == "Solana" -> stringResource(R.string.signsc_data_solana)
    request.chainName == "Cosmos" -> stringResource(R.string.signsc_data_cosmos)
    else -> stringResource(R.string.signsc_data_raw)
}

@Composable
private fun ReviewCard(
    review: PsbtReview,
    walletLabel: String,
    signing: Boolean,
    onSign: (Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val risky = review.requiresRiskAcknowledgment
    var countdown by remember(review) { mutableIntStateOf(if (risky) 10 else 0) }

    LaunchedEffect(review) {
        while (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
    }

    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (walletLabel.isBlank()) stringResource(R.string.signsc_review_title)
                else stringResource(R.string.signsc_review_title_wallet, walletLabel),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            StatusTag(
                if (risky) stringResource(R.string.signsc_risky_tx_tag)
                else stringResource(R.string.signsc_pending_tag),
                container = if (risky) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                content = if (risky) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.signsc_unsigned_txid),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MonoText(review.txid, maxLines = 2)

        Spacer(Modifier.height(12.dp))
        GvDivider()
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.signsc_inputs_count, review.inputs.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        review.inputs.forEach { input ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${shortTxid(input.txid)}:${input.vout}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        if (input.owned) stringResource(R.string.signsc_input_owned)
                        else stringResource(R.string.signsc_input_external),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (input.owned) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
                Text(
                    input.amountSat?.let(::formatBtc) ?: stringResource(R.string.signsc_amount_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        GvKeyValue(stringResource(R.string.signsc_total_input), review.totalInputSat?.let(::formatBtc) ?: stringResource(R.string.signsc_unknown), mono = true)

        Spacer(Modifier.height(12.dp))
        GvDivider()
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.signsc_outputs_count, review.outputs.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        review.outputs.forEach { output ->
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        output.address ?: output.scriptHex,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        formatBtc(output.amountSat),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                val tag = when {
                    output.isChange -> stringResource(R.string.signsc_change)
                    output.owned -> stringResource(R.string.signsc_input_owned)
                    else -> null
                }
                tag?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        GvKeyValue(stringResource(R.string.signsc_total_output), formatBtc(review.totalOutputSat), mono = true)

        Spacer(Modifier.height(12.dp))
        GvDivider()
        Spacer(Modifier.height(12.dp))
        GvKeyValue(
            stringResource(R.string.signsc_fee),
            review.feeSat?.let(::formatBtc) ?: stringResource(R.string.signsc_fee_unknown),
            mono = true
        )
        Spacer(Modifier.height(6.dp))
        GvKeyValue(stringResource(R.string.signsc_fee_rate), formatRate(review.estimatedFeeRateSatPerVb, stringResource(org.gapvault.shared.ui.R.string.qr_rate_unknown)))
        if (review.partialSignatureCount > 0) {
            Spacer(Modifier.height(6.dp))
            GvKeyValue(
                stringResource(R.string.signsc_partial_sigs),
                stringResource(R.string.signsc_partial_sigs_count, review.partialSignatureCount)
            )
        }

        if (review.warnings.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            review.warnings.forEach { warning ->
                GvBanner(warningText(warning, androidx.compose.ui.platform.LocalContext.current), error = true)
                Spacer(Modifier.height(6.dp))
            }
        }
        if (risky) {
            Spacer(Modifier.height(4.dp))
            GvBanner(
                stringResource(R.string.signsc_risky_tx_banner),
                error = true
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GvPrimaryButton(
                text = when {
                    countdown > 0 -> stringResource(R.string.signsc_risk_countdown, countdown)
                    risky -> stringResource(R.string.signsc_sign_ack_risk)
                    else -> stringResource(R.string.signsc_sign_verified)
                },
                onClick = { onSign(risky) },
                enabled = countdown == 0 && !signing,
                modifier = Modifier.weight(1f)
            )
            GvSecondaryButton(
                text = stringResource(R.string.signsc_cancel),
                onClick = onCancel,
                enabled = !signing
            )
        }
    }
}
