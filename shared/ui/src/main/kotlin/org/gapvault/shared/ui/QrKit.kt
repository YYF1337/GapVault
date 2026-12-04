@file:OptIn(androidx.camera.core.ExperimentalGetImage::class)

package org.gapvault.shared.ui

import android.content.Context
import org.gapvault.shared.ui.R

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.PsbtWarning
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.ur.PsbtUr
import org.gapvault.core.ur.TextUr
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

fun formatBtcCompact(sat: Long): String {
    val btc = BigDecimal.valueOf(sat).movePointLeft(8).setScale(8, RoundingMode.DOWN)
    return "${btc.toPlainString()} BTC"
}

fun formatBtc(sat: Long): String {
    val btc = BigDecimal.valueOf(sat).movePointLeft(8).setScale(8, RoundingMode.DOWN)
    return "${btc.toPlainString()} BTC（$sat sats）"
}

fun shortTxid(txid: String): String =
    if (txid.length <= 16) txid else txid.take(8) + "…" + txid.takeLast(8)

/** 地址中间省略，保留首尾便于人工核对。 */
fun shortAddress(address: String, head: Int = 10, tail: Int = 8): String =
    if (address.length <= head + tail + 3) {
        address
    } else {
        address.take(head) + "…" + address.takeLast(tail)
    }

fun formatTime(timestamp: Long?, pendingLabel: String): String =
    timestamp?.let {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
    } ?: pendingLabel

fun warningText(warning: PsbtWarning, context: Context): String = when (warning) {
    PsbtWarning.MISSING_PREVOUT ->
        context.getString(R.string.qr_warning_missing_prevout)
    PsbtWarning.FOREIGN_INPUT ->
        context.getString(R.string.qr_warning_foreign_input)
    PsbtWarning.NON_STANDARD_SIGHASH ->
        context.getString(R.string.qr_warning_non_standard_sighash)
    PsbtWarning.INVALID_FEE ->
        context.getString(R.string.qr_warning_invalid_fee)
    PsbtWarning.RBF ->
        context.getString(R.string.qr_warning_rbf)
}

fun BtcNetwork.displayName(context: Context): String = when (this) {
    BtcNetwork.MAINNET -> context.getString(R.string.qr_network_mainnet)
    BtcNetwork.TESTNET -> context.getString(R.string.qr_network_testnet)
    BtcNetwork.SIGNET -> "Signet"
    BtcNetwork.REGTEST -> "Regtest"
}

fun ScriptType.displayName(context: Context): String = when (this) {
    ScriptType.P2WSH -> context.getString(R.string.qr_script_p2wsh)
    ScriptType.P2SH_P2WSH -> context.getString(R.string.qr_script_p2sh_p2wsh)
    ScriptType.P2SH -> context.getString(R.string.qr_script_p2sh)
}

fun ScriptType.tagName(): String = when (this) {
    ScriptType.P2WSH -> "P2WSH"
    ScriptType.P2SH_P2WSH -> "P2SH-P2WSH"
    ScriptType.P2SH -> "P2SH"
}

fun formatRate(rate: Double?, unknownLabel: String): String =
    rate?.let { String.format(Locale.US, "%.1f sat/vB", it) } ?: unknownLabel

/** 展示动画二维码；PSBT 使用 crypto-psbt，GapVault 文本载荷使用通用文本 UR。 */
@Composable
fun AnimatedQr(content: String) {
    val isTextPayload = content.startsWith("GVW1") ||
        content.startsWith("GVD1") ||
        content.startsWith("GVS1") ||
        content.startsWith("GVM1") ||
        content.startsWith("GVM2")
    val frames = remember(content) {
        if (isTextPayload) {
            TextUr.encode(
                content,
                maxFragmentLen = if (content.startsWith("GVM")) 400 else 120
            )
        } else {
            PsbtUr.encode(content, maxFragmentLen = 120)
        }
    }
    var index by remember(content) { mutableIntStateOf(0) }

    LaunchedEffect(frames) {
        while (frames.size > 1) {
            delay(220)
            index = (index + 1) % frames.size
        }
    }

    val bitmap = remember(frames, index) { qrBitmap(frames[index], 720) }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = if (isTextPayload) {
            stringResource(R.string.qr_data_qr_cd)
        } else {
            stringResource(R.string.qr_psbt_qr_cd)
        },
        modifier = Modifier.fillMaxWidth().height(300.dp)
    )
    Text(
        stringResource(R.string.qr_ur_frame, index + 1, frames.size),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** 相机取景与 ML Kit 条码识别。 */
@Composable
fun QrScanner(
    modifier: Modifier = Modifier.fillMaxWidth().height(270.dp),
    onResult: (String) -> Unit
) = QrScannerImpl(modifier, onResult, autoRequest = true)

/** 需要用户主动点击才申请相机权限的取景器；用于常驻页面，避免一进页面就弹权限框。 */
@Composable
fun QrScannerManual(
    modifier: Modifier = Modifier.fillMaxWidth().height(270.dp),
    onResult: (String) -> Unit
) = QrScannerImpl(modifier, onResult, autoRequest = false)

@OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
private fun QrScannerImpl(
    modifier: Modifier,
    onResult: (String) -> Unit,
    autoRequest: Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted = it }

    LaunchedEffect(Unit) {
        if (autoRequest && !granted) launcher.launch(Manifest.permission.CAMERA)
    }

    if (!granted) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.qr_camera_permission_required))
            if (!autoRequest) {
                GvPrimaryButton(
                    text = stringResource(R.string.qr_enable_camera),
                    onClick = { launcher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        return
    }

    val providerRef = remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) {
        onDispose { providerRef.value?.unbindAll() }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            // SurfaceView 在 Compose 互操作里会被 MIUI 合成到错误位置（盖住文字）；
            // 改用 TextureView（COMPATIBLE），由 CameraX 通过变换矩阵对齐，屏幕上渲染正确。
            val view = PreviewView(ctx).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                val provider = future.get()
                providerRef.value = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(view.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                val scanner = BarcodeScanning.getClient()
                analysis.setAnalyzer(ContextCompat.getMainExecutor(ctx)) { proxy ->
                    val media = proxy.image
                    if (media == null) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                    scanner.process(image)
                        .addOnSuccessListener { codes ->
                            codes.firstOrNull()?.rawValue?.let(onResult)
                        }
                        .addOnCompleteListener { proxy.close() }
                }

                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            }, ContextCompat.getMainExecutor(ctx))
            view
        }
    )
}

fun qrBitmap(content: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (x in 0 until size) {
        for (y in 0 until size) {
            bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
        }
    }
    return bitmap
}

/**
 * 带扫码按钮的输入框；扫码按钮固定在输入框最右侧。
 *
 * 短字段与密码字段不显示扫码按钮：前者无扫码必要，后者不允许外部注入。
 */
@Composable
fun QrInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    isPassword: Boolean = false,
    appendOnScan: Boolean = false,
    showQr: Boolean = true
) {
    var scanning by remember { mutableStateOf(false) }
    val qrVisible = showQr && !isPassword

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        visualTransformation = if (isPassword) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        trailingIcon = if (qrVisible) {
            {
                IconButton(onClick = { scanning = true }) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.qr_scan_input))
                }
            }
        } else {
            null
        }
    )

    if (scanning) {
        QrScanDialog(
            onDismiss = { scanning = false },
            onScanned = { raw ->
                val text = raw.trim()
                if (text.isNotEmpty()) {
                    onValueChange(
                        if (appendOnScan && value.isNotBlank()) {
                            value.trimEnd() + "\n" + text
                        } else {
                            text
                        }
                    )
                }
                scanning = false
            }
        )
    }
}

@Composable
private fun QrScanDialog(onDismiss: () -> Unit, onScanned: (String) -> Unit) {
    val delivered = remember { AtomicBoolean(false) }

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
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.qr_scan_input),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.qr_cancel)
                        )
                    }
                }
                Text(
                    stringResource(R.string.qr_scan_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Surface(
                    Modifier.weight(1f).fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    QrScanner(
                        onResult = { raw ->
                            if (raw.isNotBlank() && delivered.compareAndSet(false, true)) {
                                onScanned(raw)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

/**
 * 只读数据展示框，右侧固定二维码按钮；按下显示该数据的二维码与完整文本。
 *
 * [sensitive] 为真时，显示前先弹出隐私警告。
 */
@Composable
fun QrDataField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
    secondary: String? = null,
    sensitive: Boolean = false
) {
    var showQr by remember { mutableStateOf(false) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            onClick = { showQr = true },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        value,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                    secondary?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    Icons.Outlined.QrCode2,
                    contentDescription = stringResource(R.string.qr_show_qr),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            }
        }
    }

    if (showQr) {
        QrDataDialog(
            title = label,
            data = value,
            onDismiss = { showQr = false },
            warning = if (sensitive) stringResource(R.string.qr_sensitive_data_warning) else null
        )
    }
}

/** 地址或交易数据的纯二维码弹窗。 */
@Composable
fun QrImageDialog(
    title: String,
    data: String,
    allowCopy: Boolean = true,
    onDismiss: () -> Unit
) {
    QrDataDialog(title = title, data = data, onDismiss = onDismiss, allowCopy = allowCopy)
}

/** 二维码数据弹窗；[warning] 不为空时先显示确认警告。 */
@Composable
fun QrDataDialog(
    title: String,
    data: String,
    onDismiss: () -> Unit,
    warning: String? = null,
    allowCopy: Boolean = false
) {
    var confirmed by remember(warning) { mutableStateOf(warning == null) }

    // 敏感内容展示期间禁止截屏，离开弹窗立即恢复。
    if (warning != null) SecureWindow()

    if (!confirmed) {
        SensitiveWarningDialog(
            title = stringResource(R.string.qr_show_title, title),
            message = warning.orEmpty(),
            onConfirm = { confirmed = true },
            onDismiss = onDismiss
        )
        return
    }

    val bitmap = remember(data) { qrBitmap(data, 720) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = androidx.compose.ui.graphics.Color.White, shape = MaterialTheme.shapes.medium) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.qr_qr_code_title, title),
                        modifier = Modifier.fillMaxWidth().height(280.dp).padding(8.dp)
                    )
                }
                SelectionContainer {
                    Text(
                        data,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState())
                    )
                }
                if (allowCopy) {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    var copied by remember(data) { mutableStateOf(false) }
                    TextButton(
                        onClick = {
                            GvClipboard.copy(context, data)
                            copied = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(
                                if (copied) R.string.qr_copied else R.string.qr_copy
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.qr_close)) }
        }
    )
}

/** 显示敏感数据前的环境确认。 */
@Composable
fun SensitiveWarningDialog(    title: String,
    message: String,
    confirmLabel: String = stringResource(R.string.qr_confirm_show),
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message, style = MaterialTheme.typography.bodySmall)
                Text(
                    stringResource(R.string.qr_privacy_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.qr_cancel)) }
        }
    )
}

@Composable
fun MonoText(text: String, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/**
 * 敏感弹窗展示期间设置 FLAG_SECURE，阻止截屏与录屏。
 * 仅在 warning 非空（助记词 / 私钥 / view key）的弹窗调用，地址二维码不受影响。
 */
@Composable
private fun SecureWindow() {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
