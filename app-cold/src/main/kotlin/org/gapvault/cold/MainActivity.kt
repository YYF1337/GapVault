package org.gapvault.cold

import android.content.Context
import org.gapvault.shared.ui.*
import org.gapvault.cold.R
import org.gapvault.cold.security.DeviceSecurity
import org.gapvault.cold.security.DeviceSecurityReport
import org.gapvault.cold.security.CheckResult
import org.gapvault.cold.security.RiskLevel
import org.gapvault.cold.security.SecurityCheckId
import org.gapvault.cold.security.SecurityGateScreen

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import org.gapvault.cold.auth.AuthController
import org.gapvault.cold.ui.AppSettings
import org.gapvault.cold.ui.MessageDialog
import org.gapvault.cold.ui.PasswordCharsField
import org.gapvault.cold.ui.rememberPasswordCharsState
import org.gapvault.cold.ui.SettingsScreen
import org.gapvault.cold.ui.SignScreen
import org.gapvault.cold.ui.ThemeMode
import org.gapvault.cold.ui.WalletHubScreen

class MainActivity : FragmentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(GapVaultApp.applyLanguage(newBase))
    }

    private val handler = Handler(Looper.getMainLooper())
    private val idleLock = Runnable { coldVm.lockIfIdle() }
    private val coldVm: ColdViewModel by lazy {
        ViewModelProvider(this)[ColdViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        AppSettings.init(applicationContext)
        AppSettings.onAutoLockChanged = { resetIdleTimer() }
        setContent {
            val darkTheme = when (AppSettings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            GapVaultTheme(darkTheme = darkTheme) {
                ThemeSystemBars(darkTheme)
                GvScreen(darkTheme = darkTheme) {
                    Surface(
                        Modifier.fillMaxSize(),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ) {
                        ColdApp()
                    }
                }
            }
        }
    }

    /** 任意触摸或按键视为用户活动，重置无操作计时。 */
    override fun onUserInteraction() {
        super.onUserInteraction()
        resetIdleTimer()
    }

    override fun onResume() {
        super.onResume()
        resetIdleTimer()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(idleLock)
    }

    override fun onDestroy() {
        AppSettings.onAutoLockChanged = null
        handler.removeCallbacks(idleLock)
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(idleLock)
        if (!isChangingConfigurations) {
            coldVm.lockIfIdle()
        }
    }

    internal fun resetIdleTimer() {
        handler.removeCallbacks(idleLock)
        if (!coldVm.unlocked) return
        val seconds = AppSettings.autoLockSeconds
        if (seconds > 0) {
            handler.postDelayed(idleLock, seconds * 1000L)
        }
    }
}

@Composable
private fun ColdApp(vm: ColdViewModel = viewModel()) {
    val activity = LocalContext.current as? MainActivity
    LaunchedEffect(vm.unlocked) {
        if (vm.unlocked) activity?.resetIdleTimer()
    }
    // 启动安全检查：本地只读，CRITICAL 风险禁止进入钱包功能。
    var securityReport by remember { mutableStateOf<DeviceSecurityReport?>(null) }
    var securityGatePassed by remember { mutableStateOf(false) }
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        securityReport = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            DeviceSecurity.runChecks(appContext)
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
            Surface(
                Modifier.fillMaxSize(),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                val report = securityReport
                if (report != null) {
                    val token = report.level.name + "|" + report.checks.joinToString(",") {
                        "${it.id}:${it.result}"
                    }
                    // 仅对可行动的风险弹门禁；系统分区无法由普通应用校验，单独不拦。
                    val actionable = report.checks.any { check ->
                        check.id != SecurityCheckId.SYSTEM_INTEGRITY &&
                            check.result != CheckResult.PASS
                    }
                    val gateRequired = report.level == RiskLevel.CRITICAL ||
                        (actionable && AppSettings.securityAckToken != token)
                    when {
                        gateRequired && !securityGatePassed ->
                            SecurityGateScreen(
                                report = report,
                                onContinue = {
                                    if (report.level != RiskLevel.CRITICAL) {
                                        AppSettings.acknowledgeSecurity(token)
                                        securityGatePassed = true
                                    }
                                },
                                onExit = { activity?.finish() }
                            )
                        !vm.hasVault -> SetupVaultScreen(vm)
                        !vm.unlocked -> UnlockScreen(vm)
                        else -> MainScaffold(vm)
                    }
                }
            }
        }
        MessageDialog(vm)
    }
}

@Composable
private fun SetupVaultScreen(vm: ColdViewModel) {
    val passwordState = rememberPasswordCharsState()
    val confirmState = rememberPasswordCharsState()
    val valid = passwordState.length >= 8 && confirmState.matches(passwordState)

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GvBrandMark(52.dp)
            Column(Modifier.padding(start = 14.dp)) {
                Text("GapVault", style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(R.string.core_app_subtitle),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        GvHeroCard {
            Text(
                stringResource(R.string.core_hero_badge),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.core_hero_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.core_hero_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        GvCard {
            Text(stringResource(R.string.core_checklist_title), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            ChecklistItem(stringResource(R.string.core_checklist_no_sim))
            Spacer(Modifier.height(8.dp))
            ChecklistItem(stringResource(R.string.core_checklist_no_usb))
            Spacer(Modifier.height(8.dp))
            ChecklistItem(stringResource(R.string.core_checklist_offline_backup))
        }

        SectionHeader(
            stringResource(R.string.core_setup_password_title),
            subtitle = stringResource(R.string.core_setup_password_hint)
        )
        PasswordCharsField(
            state = passwordState,
            label = stringResource(R.string.core_setup_password_label),
            modifier = Modifier.fillMaxWidth()
        )
        if (passwordState.length > 0) {
            val text = passwordState.text()
            val classes = listOf(
                text.any(Char::isLowerCase),
                text.any(Char::isUpperCase),
                text.any(Char::isDigit),
                text.any { !it.isLetterOrDigit() }
            ).count { it }
            val strength = when {
                text.length >= 12 && classes >= 3 -> 3
                text.length >= 10 && classes >= 2 -> 2
                else -> 1
            }
            Text(
                stringResource(
                    when (strength) {
                        3 -> R.string.core_pwd_strength_strong
                        2 -> R.string.core_pwd_strength_medium
                        else -> R.string.core_pwd_strength_weak
                    }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = when (strength) {
                    3 -> MaterialTheme.colorScheme.primary
                    2 -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.error
                }
            )
        }
        PasswordCharsField(
            state = confirmState,
            label = stringResource(R.string.core_setup_password_confirm),
            modifier = Modifier.fillMaxWidth()
        )
        if (passwordState.length > 0 && confirmState.length > 0 && !confirmState.matches(passwordState)) {
            GvBanner(stringResource(R.string.core_password_mismatch), error = true)
        }
        GvPrimaryButton(
            text = if (vm.busy) stringResource(R.string.core_creating) else stringResource(R.string.core_create_vault),
            enabled = valid && !vm.busy,
            onClick = {
                vm.createVault(passwordState.copy()) {
                    passwordState.wipe()
                    confirmState.wipe()
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun UnlockScreen(vm: ColdViewModel) {
    val activity = LocalContext.current as? FragmentActivity
    val ctx = LocalContext.current
    val auth = remember(activity) { activity?.let { AuthController(it) } }
    val passwordState = rememberPasswordCharsState()

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(36.dp))
        GvBrandMark(84.dp)
        Text("GapVault", style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.core_vault_locked),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        GvCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.core_unlock_vault), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(12.dp))
            PasswordCharsField(
                state = passwordState,
                label = stringResource(R.string.core_unlock_password_label),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            GvPrimaryButton(
                text = if (vm.busy) stringResource(R.string.core_unlocking) else stringResource(R.string.core_unlock),
                enabled = passwordState.length > 0 && !vm.busy,
                onClick = {
                    vm.unlockWithPassword(passwordState.copy()) { ok ->
                        if (ok) passwordState.wipe()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (auth?.isAvailable() == true) {
                Spacer(Modifier.height(10.dp))
                GvSecondaryButton(
                    text = stringResource(R.string.core_biometric_button),
                    enabled = !vm.busy,
                    onClick = {
                        vm.beginAuth()
                        auth.authenticate(
                            title = ctx.getString(R.string.core_unlock_vault),
                            subtitle = ctx.getString(R.string.core_biometric_prompt_subtitle),
                            onSuccess = { proof ->
                                vm.endAuth()
                                vm.unlockWithKeystore(proof) { }
                            },
                            onFailure = {
                                vm.endAuth()
                                vm.showMessage(it)
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Text(
            stringResource(R.string.core_unlock_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun ChecklistItem(text: String, risky: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "•",
            color = if (risky) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (risky) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(vm: ColdViewModel) {
    var tab by remember { mutableIntStateOf(0) }

    // 底部 Tab 非首页时，系统返回先回到钱包首页；嵌套页面的回退
    // 由 WalletHubScreen 内层的 BackHandler 优先接管。
    androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            GvTopBar(
                title = "GapVault",
                subtitle = when (tab) {
                    0 -> stringResource(R.string.core_subtitle_wallets)
                    1 -> stringResource(R.string.core_subtitle_sign)
                    else -> stringResource(R.string.core_subtitle_settings)
                },
                actions = {
                    IconButton(onClick = { vm.lock() }) {
                        Icon(Icons.Outlined.Lock, contentDescription = stringResource(R.string.core_lock_now))
                    }
                }
            )
        },
        bottomBar = {
            GvBottomBar(
                items = listOf(
                    GvNavItem(Icons.Outlined.AccountBalanceWallet, stringResource(R.string.core_tab_wallet)),
                    GvNavItem(Icons.Outlined.QrCode2, stringResource(R.string.core_tab_sign)),
                    GvNavItem(Icons.Outlined.Settings, stringResource(R.string.core_tab_settings))
                ),
                selected = tab,
                onSelect = { tab = it }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> WalletHubScreen(vm)
                1 -> SignScreen(vm)
                else -> SettingsScreen(vm)
            }
        }
    }
}
