package org.gapvault.cold.ui

import org.gapvault.shared.ui.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import org.gapvault.cold.ColdViewModel
import org.gapvault.cold.R
import org.gapvault.cold.auth.AuthController
import org.gapvault.cold.auth.AuthGrant
import org.gapvault.cold.auth.SensitiveAction

/**
 * 敏感操作前的二次认证。
 *
 * [action] 非空时要求自定义密码 + 生物识别/设备凭证；为空时仅要求自定义密码。
 */
@Composable
internal fun SensitiveActionGate(
    title: String,
    vm: ColdViewModel,
    action: SensitiveAction? = null,
    onDismiss: () -> Unit,
    onAuthorized: (AuthGrant?) -> Unit,
    allowBiometric: Boolean = true,
    hint: String? = null
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val auth = remember(activity) { activity?.let { AuthController(it) } }
    val passwordState = rememberPasswordCharsState()
    var passwordOk by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var biometricOk by remember { mutableStateOf(false) }
    var riskAck by remember { mutableStateOf(false) }
    val dual = action != null
    val secondFactorAvailable = !dual || (allowBiometric && auth?.isAvailable() == true)
    // 设备没有锁屏/生物识别时不能把功能彻底锁死：退化为密码 + 显式风险确认。
    val passwordOnlyFallback = dual && !secondFactorAvailable
    val canContinue = if (dual) {
        passwordOk && (biometricOk || (passwordOnlyFallback && riskAck))
    } else {
        passwordState.length > 0
    }

    fun dismiss() {
        passwordState.wipe()
        onDismiss()
    }

    val hintText = hint ?: stringResource(
        if (dual) R.string.auth_gate_sensitive_hint else R.string.auth_gate_password_hint
    )

    AlertDialog(
        onDismissRequest = { if (!verifying) {
            passwordState.wipe()
            onDismiss()
        } },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(hintText, style = MaterialTheme.typography.bodySmall)
                if (dual && !secondFactorAvailable) {
                    Text(
                        stringResource(R.string.auth_gate_second_fallback),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (dual) {
                    Text(
                        stringResource(R.string.auth_gate_step_password),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                PasswordCharsField(
                    state = passwordState,
                    label = stringResource(R.string.auth_gate_password_label),
                    modifier = Modifier.fillMaxWidth(),
                    onTextChanged = { passwordOk = false }
                )
                if (dual) {
                    if (!passwordOk) {
                        TextButton(
                            enabled = passwordState.length > 0 && !verifying,
                            onClick = {
                                verifying = true
                                vm.verifyPassword(passwordState.copy()) { ok ->
                                    verifying = false
                                    passwordState.wipe()
                                    passwordOk = ok
                                    if (!ok) vm.showMessage(context.getString(R.string.auth_gate_wrong_password))
                                }
                            }
                        ) { Text(stringResource(R.string.auth_gate_verify_password)) }
                    } else {
                        Text(
                            stringResource(R.string.auth_gate_password_verified),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (dual) {
                    Text(
                        stringResource(
                            if (passwordOnlyFallback) R.string.auth_gate_step_fallback
                            else R.string.auth_gate_step_second
                        ),
                        style = MaterialTheme.typography.labelMedium
                    )
                    when {
                        !secondFactorAvailable -> Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = riskAck, onCheckedChange = { riskAck = it })
                            Text(
                                stringResource(R.string.auth_gate_risk_ack),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        !biometricOk -> GvSecondaryButton(
                            text = stringResource(R.string.auth_gate_biometric_button),
                            onClick = {
                                vm.beginAuth()
                                auth?.authenticate(
                                    title = title,
                                    subtitle = context.getString(R.string.auth_gate_biometric_subtitle),
                                    onSuccess = {
                                        vm.endAuth()
                                        biometricOk = true
                                    },
                                    onFailure = {
                                        vm.endAuth()
                                        vm.showMessage(it)
                                    }
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        else -> Text(
                            stringResource(R.string.auth_gate_second_verified),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (verifying) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.padding(4.dp))
                        Text(
                            stringResource(R.string.auth_gate_verifying),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canContinue && !verifying,
                onClick = {
                    if (dual) {
                        val grant = action?.let { AuthGrant.issue(it) }
                        onAuthorized(grant)
                        dismiss()
                    } else {
                        verifying = true
                        vm.verifyPassword(passwordState.copy()) { ok ->
                            verifying = false
                            passwordState.wipe()
                            if (ok) {
                                onAuthorized(null)
                                onDismiss()
                            } else {
                                vm.showMessage(context.getString(R.string.auth_gate_wrong_password))
                            }
                        }
                    }
                }
            ) { Text(stringResource(R.string.auth_gate_continue)) }
        },
        dismissButton = {
            TextButton(onClick = { if (!verifying) dismiss() }, enabled = !verifying) {
                Text(stringResource(R.string.signsc_cancel))
            }
        }
    )
}

@Composable
internal fun MessageDialog(vm: ColdViewModel) {
    val text = vm.message ?: return
    // 长错误信息两段式展示：先给一句话结论，技术细节默认折叠，可展开查看。
    val lengthy = text.length > 160 || text.contains('\n')
    var expanded by remember(text) { mutableStateOf(!lengthy) }
    AlertDialog(
        onDismissRequest = vm::clearMessage,
        title = { Text(stringResource(R.string.core_message_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    if (expanded) text else text.lineSequence().first().take(160),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (lengthy) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(
                            stringResource(
                                if (expanded) R.string.core_message_hide_details
                                else R.string.core_message_show_details
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = vm::clearMessage) {
                Text(stringResource(R.string.core_message_ok))
            }
        }
    )
}
