package org.gapvault.cold.ui

import org.gapvault.shared.ui.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import org.gapvault.cold.BuildConfig
import org.gapvault.cold.ColdViewModel
import org.gapvault.cold.R
import org.gapvault.cold.auth.AuthController
import org.gapvault.cold.auth.AuthGrant
import org.gapvault.cold.auth.SensitiveAction
import org.gapvault.cold.vault.AuthPolicy

@Composable
internal fun SettingsScreen(vm: ColdViewModel) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val auth = remember(activity) { activity?.let { AuthController(it) } }

    var wipeGate by remember { mutableStateOf(false) }
    var wipeGrant by remember { mutableStateOf<AuthGrant?>(null) }
    var confirmWipe by remember { mutableStateOf(false) }
    var policyGate by remember { mutableStateOf(false) }
    var pendingPolicy by remember { mutableStateOf<AuthPolicy?>(null) }
    var autoLockText by remember {
        mutableStateOf(if (AppSettings.autoLockSeconds == 0) "0" else AppSettings.autoLockSeconds.toString())
    }
    var autoLockGate by remember { mutableStateOf(false) }
    var pendingAutoLock by remember { mutableStateOf(0) }
    val biometricAvailable = auth?.isAvailable() == true

    fun requestPolicyChange(requireBiometric: Boolean, requirePassword: Boolean) {
        if (!requireBiometric && !requirePassword) {
            vm.showMessage(context.getString(R.string.setsc_keep_one_method))
            return
        }
        pendingPolicy = AuthPolicy(requireBiometric, requirePassword)
        policyGate = true
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionHeader(
            stringResource(R.string.setsc_section_appearance),
            subtitle = stringResource(R.string.setsc_appearance_subtitle)
        )
        SettingsCard(
            icon = Icons.Outlined.Palette,
            title = stringResource(R.string.setsc_theme_mode)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.values().forEach { mode ->
                    GvChip(
                        text = stringResource(mode.labelRes),
                        selected = AppSettings.themeMode == mode,
                        onClick = { AppSettings.updateTheme(mode) }
                    )
                }
            }
        }

        SettingsCard(icon = Icons.Outlined.Language, title = stringResource(R.string.settings_language)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LanguageMode.values().forEach { mode ->
                    GvChip(
                        text = mode.label ?: stringResource(mode.labelRes!!),
                        selected = AppSettings.languageMode == mode,
                        onClick = { AppSettings.updateLanguage(mode) }
                    )
                }
            }
            Text(
                stringResource(R.string.setsc_language_restart_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionHeader(
            stringResource(R.string.setsc_section_autolock),
            subtitle = stringResource(R.string.setsc_autolock_subtitle)
        )
        SettingsCard(icon = Icons.Outlined.Lock, title = stringResource(R.string.settings_auto_lock)) {
            Text(
                stringResource(R.string.setsc_autolock_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = autoLockText,
                    onValueChange = { autoLockText = it.filter(Char::isDigit).take(4) },
                    label = { Text(stringResource(R.string.setsc_seconds)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                GvPrimaryButton(
                    text = stringResource(R.string.setsc_save),
                    onClick = {
                        val seconds = autoLockText.toIntOrNull() ?: 0
                        if (seconds != 0 && seconds < 15) {
                            vm.showMessage(context.getString(R.string.setsc_autolock_min))
                        } else {
                            pendingAutoLock = seconds
                            autoLockGate = true
                        }
                    },
                    modifier = Modifier.width(96.dp)
                )
            }
            Text(
                if (AppSettings.autoLockSeconds == 0) {
                    stringResource(R.string.setsc_autolock_current_off)
                } else {
                    stringResource(R.string.setsc_autolock_current, AppSettings.autoLockSeconds)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        SectionHeader(
            stringResource(R.string.setsc_section_signing_auth),
            subtitle = stringResource(R.string.setsc_signing_subtitle)
        )
        SettingsCard(icon = Icons.Outlined.Security, title = stringResource(R.string.setsc_auth_methods)) {
            Text(
                stringResource(R.string.setsc_auth_change_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CheckRow(
                checked = vm.authPolicy.requirePassword,
                title = stringResource(R.string.setsc_custom_password),
                subtitle = stringResource(R.string.setsc_argon2_subtitle),
                onCheckedChange = { checked ->
                    requestPolicyChange(vm.authPolicy.requireBiometric, checked)
                }
            )
            CheckRow(
                checked = vm.authPolicy.requireBiometric,
                enabled = biometricAvailable || vm.authPolicy.requireBiometric,
                title = stringResource(R.string.setsc_biometric_title),
                subtitle = if (biometricAvailable) stringResource(R.string.setsc_device_available)
                    else stringResource(R.string.setsc_device_unavailable),
                onCheckedChange = { checked ->
                    requestPolicyChange(checked, vm.authPolicy.requirePassword)
                }
            )
        }

        SectionHeader(stringResource(R.string.setsc_section_security))
        SettingsCard(icon = Icons.Outlined.Lock, title = stringResource(R.string.setsc_vault)) {
            GvKeyValue(
                stringResource(R.string.setsc_unlock_method),
                stringResource(
                    R.string.setsc_biometric_status,
                    if (biometricAvailable) stringResource(R.string.setsc_available)
                    else stringResource(R.string.setsc_unavailable)
                )
            )
            GvKeyValue(stringResource(R.string.setsc_custom_password), stringResource(R.string.setsc_enabled))
            GvKeyValue(stringResource(R.string.setsc_static_encryption), "AES-256-GCM")
            GvKeyValue(stringResource(R.string.setsc_key_wrapping), "Keystore + Argon2id")
            GvKeyValue(
                stringResource(R.string.setsc_lock_policy),
                if (AppSettings.autoLockSeconds == 0) {
                    stringResource(R.string.setsc_policy_manual)
                } else {
                    stringResource(R.string.setsc_policy_auto, AppSettings.autoLockSeconds)
                }
            )
        }
        GvPrimaryButton(
            text = stringResource(R.string.lock_now),
            onClick = { vm.lock() },
            icon = Icons.Outlined.Lock,
            modifier = Modifier.fillMaxWidth()
        )
        GvSecondaryButton(
            text = stringResource(R.string.settings_wipe),
            onClick = { wipeGate = true },
            danger = true,
            modifier = Modifier.fillMaxWidth()
        )

        SectionHeader(stringResource(R.string.setsc_section_boundary))
        SettingsCard(icon = Icons.Outlined.Info, title = stringResource(R.string.setsc_airgap_title)) {
            Text(
                stringResource(R.string.setsc_airgap_internet),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.setsc_airgap_no_query),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.setsc_airgap_wipe_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text(
            "GapVault ${BuildConfig.VERSION_NAME} · Apache-2.0",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }

    if (policyGate) {
        val pending = pendingPolicy
        SensitiveActionGate(
            title = stringResource(R.string.setsc_gate_change_auth),
            vm = vm,
            allowBiometric = false,
            hint = stringResource(R.string.setsc_gate_change_auth_hint),
            onDismiss = {
                policyGate = false
                pendingPolicy = null
            },
            onAuthorized = { _ ->
                if (pending != null) {
                    vm.updateAuthPolicy(pending.requireBiometric, pending.requirePassword) { }
                }
                policyGate = false
                pendingPolicy = null
            }
        )
    }

    if (autoLockGate) {
        SensitiveActionGate(
            title = stringResource(R.string.setsc_gate_change_autolock),
            vm = vm,
            allowBiometric = false,
            hint = stringResource(R.string.setsc_gate_change_autolock_hint),
            onDismiss = { autoLockGate = false },
            onAuthorized = { _ ->
                AppSettings.updateAutoLock(pendingAutoLock)
                autoLockText = pendingAutoLock.toString()
                vm.showMessage(
                    if (pendingAutoLock == 0) context.getString(R.string.setsc_autolock_disabled)
                    else context.getString(R.string.setsc_autolock_set, pendingAutoLock)
                )
                autoLockGate = false
            }
        )
    }

    if (wipeGate) {
        SensitiveActionGate(
            title = stringResource(R.string.settings_wipe),
            vm = vm,
            action = SensitiveAction.WIPE_VAULT,
            onDismiss = { wipeGate = false },
            onAuthorized = { grant ->
                wipeGrant = grant
                confirmWipe = true
            }
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text(stringResource(R.string.setsc_wipe_confirm_title)) },
            text = { Text(stringResource(R.string.setsc_wipe_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    val grant = wipeGrant
                    confirmWipe = false
                    wipeGrant = null
                    if (grant != null) vm.wipeVault(grant)
                }) { Text(stringResource(R.string.setsc_wipe_permanent_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) { Text(stringResource(R.string.wallet_cancel)) }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    GvCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconBubble(icon, size = 34.dp)
            Text(title, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun CheckRow(
    checked: Boolean,
    title: String,
    subtitle: String,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
