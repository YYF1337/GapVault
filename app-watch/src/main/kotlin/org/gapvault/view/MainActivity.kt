package org.gapvault.view

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.gapvault.shared.ui.GapVaultTheme
import org.gapvault.shared.ui.GvBottomBar
import org.gapvault.shared.ui.GvCard
import org.gapvault.shared.ui.ThemeSystemBars
import org.gapvault.shared.ui.GvNavItem
import org.gapvault.shared.ui.GvScreen
import org.gapvault.shared.ui.GvTopBar
import org.gapvault.view.ui.DappHome
import org.gapvault.view.ui.WatchHome
import org.gapvault.view.ui.WatchSettings

private data class DeepLink(val uri: String, val id: Int)

class MainActivity : ComponentActivity() {

    private val deepLink = mutableStateOf<DeepLink?>(null)
    private val requestedTab = mutableStateOf<Int?>(null)
    private var deepLinkId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 观察端展示地址与余额，同样禁止截屏与最近任务预览。
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        dispatchIntent(intent)
        setContent {
            val dark = isSystemInDarkTheme()
            GapVaultTheme(darkTheme = dark) {
                ThemeSystemBars(dark)
                GvScreen {
                    WatchApp(
                        deepLink = deepLink.value,
                        requestedTab = requestedTab.value,
                        onDeepLinkConsumed = { deepLink.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchIntent(intent)
    }

    /** 浏览器或外部应用通过 wc: / tc: / tonconnect: 拉起。 */
    private fun dispatchIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.dataString?.takeIf { it.isNotBlank() } ?: return
        deepLinkId += 1
        deepLink.value = DeepLink(uri, deepLinkId)
        requestedTab.value = 1
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchApp(
    deepLink: DeepLink?,
    requestedTab: Int?,
    onDeepLinkConsumed: () -> Unit,
    vm: WatchViewModel = viewModel()
) {
    var tab by remember { mutableIntStateOf(0) }

    // 底部 Tab 非首页时，系统返回先回到钱包首页；观察端的网络/地址层级
    // 由 WatchHome 内层的 BackHandler 优先接管。
    androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }

    LaunchedEffect(requestedTab) {
        requestedTab?.let { tab = it }
    }

    LaunchedEffect(deepLink) {
        val event = deepLink ?: return@LaunchedEffect
        tab = 1
        vm.handleDeepLink(event.uri)
        onDeepLinkConsumed()
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            GvTopBar(
                title = "GapVault View",
                subtitle = when (tab) {
                    0 -> stringResource(R.string.wvm_subtitle_watch)
                    1 -> stringResource(R.string.wvm_subtitle_dapp)
                    else -> stringResource(R.string.wvm_subtitle_settings)
                },
                actions = {
                    if (vm.selectedWallet != null) {
                        IconButton(onClick = vm::sync) {
                            Icon(Icons.Outlined.Sync, contentDescription = stringResource(R.string.wvm_sync_cd))
                        }
                    }
                }
            )
        },
        bottomBar = {
            GvBottomBar(
                items = listOf(
                    GvNavItem(Icons.Outlined.AccountBalanceWallet, stringResource(R.string.wvm_nav_wallet)),
                    GvNavItem(Icons.Outlined.Hub, "dApp"),
                    GvNavItem(Icons.Outlined.Settings, stringResource(R.string.wvm_nav_settings))
                ),
                selected = tab,
                onSelect = { tab = it }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            vm.message?.let { text ->
                MessageBanner(text = text, onDismiss = vm::clearMessage)
            }
            Box(Modifier.fillMaxWidth().widthIn(max = 760.dp)) {
                when (tab) {
                    0 -> WatchHome(vm)
                    1 -> DappHome(vm)
                    else -> WatchSettings(vm)
                }
            }
        }
    }
}

@Composable
private fun MessageBanner(text: String, onDismiss: () -> Unit) {
    GvCard(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.wvm_close)) }
        }
    }
}
