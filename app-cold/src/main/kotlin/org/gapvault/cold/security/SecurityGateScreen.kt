package org.gapvault.cold.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.gapvault.cold.R
import org.gapvault.shared.ui.GvCard

private fun resultLabel(result: CheckResult): Int = when (result) {
    CheckResult.PASS -> R.string.security_result_pass
    CheckResult.WARN -> R.string.security_result_warn
    CheckResult.FAIL -> R.string.security_result_fail
    CheckResult.UNKNOWN -> R.string.security_result_unknown
}

@Composable
private fun resultColor(result: CheckResult) = when (result) {
    CheckResult.PASS -> MaterialTheme.colorScheme.primary
    CheckResult.WARN -> MaterialTheme.colorScheme.error
    CheckResult.FAIL -> MaterialTheme.colorScheme.error
    CheckResult.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun levelLabel(level: RiskLevel): Int = when (level) {
    RiskLevel.LOW -> R.string.security_level_low
    RiskLevel.MEDIUM -> R.string.security_level_medium
    RiskLevel.HIGH -> R.string.security_level_high
    RiskLevel.CRITICAL -> R.string.security_level_critical
    RiskLevel.UNKNOWN -> R.string.security_level_medium
}

private fun checkTitle(id: SecurityCheckId): Int = when (id) {
    SecurityCheckId.ROOT_INDICATORS -> R.string.security_root
    SecurityCheckId.DEBUGGER -> R.string.security_debug
    SecurityCheckId.HOOK_FRAMEWORKS -> R.string.security_hook
    SecurityCheckId.APK_SIGNATURE -> R.string.security_signature
    SecurityCheckId.SYSTEM_INTEGRITY -> R.string.security_system
}

/**
 * 启动安全门：展示设备检查结果，风险为 CRITICAL 时禁止进入钱包功能，
 * 其余风险需用户知情后继续。LOW 不进入本页。
 */
@Composable
fun SecurityGateScreen(
    report: DeviceSecurityReport,
    onContinue: () -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    var showDetail by remember { mutableStateOf(false) }
    var baselineReset by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(stringResource(R.string.security_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(levelLabel(report.level)),
            style = MaterialTheme.typography.titleMedium,
            color = resultColor(
                when (report.level) {
                    RiskLevel.LOW -> CheckResult.PASS
                    RiskLevel.CRITICAL -> CheckResult.FAIL
                    RiskLevel.UNKNOWN -> CheckResult.UNKNOWN
                    else -> CheckResult.WARN
                }
            )
        )

        report.checks.forEach { check ->
            GvCard {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(checkTitle(check.id)),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            stringResource(resultLabel(check.result)),
                            style = MaterialTheme.typography.labelMedium,
                            color = resultColor(check.result)
                        )
                    }
                    Text(
                        check.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        GvCard {
            Text(stringResource(R.string.security_note_title), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.security_note_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (report.level == RiskLevel.CRITICAL) {
            Text(
                stringResource(R.string.security_critical_block),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            TextButton(onClick = {
                SignatureBaseline.reset(context)
                baselineReset = true
            }) {
                Text(
                    if (baselineReset) {
                        stringResource(R.string.security_baseline_reset)
                    } else {
                        stringResource(R.string.security_reset_baseline)
                    }
                )
            }
            Button(
                onClick = onExit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text(stringResource(R.string.security_exit)) }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showDetail = !showDetail },
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Text(
                        stringResource(
                            if (showDetail) R.string.security_hide_detail else R.string.security_view_detail
                        )
                    )
                }
                Button(
                    onClick = onContinue,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.security_continue)) }
            }
            OutlinedButton(
                onClick = onExit,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text(stringResource(R.string.security_exit)) }
        }

        if (showDetail) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    report.checks.forEach { check ->
                        Text(
                            stringResource(checkTitle(check.id)) +
                                "（" + stringResource(resultLabel(check.result)) + "）：${check.detail}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}
