package org.gapvault.view.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.gapvault.core.ur.PsbtUrDecoder
import org.gapvault.shared.ui.QrScanner
import org.gapvault.view.R
import java.util.concurrent.atomic.AtomicBoolean

/** 扫描冷端返回的 PSBT；支持 crypto-psbt 多帧 UR 与单帧 base64。 */
@Composable
internal fun PsbtScanDialog(onDismiss: () -> Unit, onDecoded: (String) -> Unit) {
    val decoder = remember { PsbtUrDecoder() }
    val delivered = remember { AtomicBoolean(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.watch_scan_signed_psbt)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QrScanner { raw ->
                    if (delivered.get()) return@QrScanner
                    val text = raw.trim()
                    val psbt = if (text.startsWith("UR:", ignoreCase = true)) {
                        runCatching {
                            decoder.receive(text)?.also { progress = decoder.progress.toFloat() }
                        }.getOrNull()
                    } else if (text.startsWith("cHNidP")) {
                        progress = 1f
                        text
                    } else {
                        null
                    }
                    if (psbt != null && delivered.compareAndSet(false, true)) {
                        onDecoded(psbt)
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (progress > 0f) {
                        stringResource(R.string.watch_received, (progress * 100).toInt())
                    } else {
                        stringResource(R.string.watch_qr_align_hint)
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.watch_cancel)) } }
    )
}
