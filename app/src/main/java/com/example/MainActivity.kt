package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.TunnelState
import com.example.ui.MagicTunnelViewModel
import com.example.ui.screens.JournalScreen
import com.example.ui.screens.ServersScreen
import com.example.ui.screens.TunnelHomeScreen
import com.example.ui.theme.MagicTunnelTheme

private enum class MagicTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
) {
    TUNNEL(R.string.nav_tunnel, Icons.Rounded.Shield, Icons.Outlined.Shield, "nav_tunnel"),
    SERVERS(R.string.nav_servers, Icons.Rounded.Dns, Icons.Outlined.Dns, "nav_servers"),
    JOURNAL(R.string.nav_journal, Icons.Rounded.History, Icons.Outlined.History, "nav_journal"),
}

class MainActivity : ComponentActivity() {
    private val viewModel: MagicTunnelViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val snapshot by viewModel.uiState.collectAsStateWithLifecycle()
            MagicTunnelTheme(themeMode = snapshot.themeMode) {
                MagicTunnelRoot(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun MagicTunnelRoot(viewModel: MagicTunnelViewModel) {
    val context = LocalContext.current
    val snapshot by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(MagicTab.TUNNEL) }
    val snackbarHostState = remember { SnackbarHostState() }
    val vpnDeniedMessage = stringResource(R.string.vpn_permission_denied)

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpn()
        } else {
            viewModel.showHint(vpnDeniedMessage)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        // Proceed with VPN start whether notification permission is granted or denied
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpn()
        }
    }

    fun requestStartVpn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpn()
        }
    }

    fun toggleVpn() {
        when (snapshot.tunnelState) {
            TunnelState.CONNECTED, TunnelState.CONNECTING, TunnelState.SWITCHING -> viewModel.stopVpn()
            TunnelState.DISCONNECTED, TunnelState.ERROR -> requestStartVpn()
        }
    }

    LaunchedEffect(snapshot.statusHint) {
        val hint = snapshot.statusHint
        if (!hint.isNullOrBlank()) {
            snackbarHostState.showSnackbar(hint)
            viewModel.clearHint()
        }
    }

    if (currentTab != MagicTab.TUNNEL) {
        BackHandler { currentTab = MagicTab.TUNNEL }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        MagicTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                modifier = Modifier.testTag(tab.tag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        MagicTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                modifier = Modifier.testTag(tab.tag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        MagicTab.TUNNEL -> TunnelHomeScreen(
                            snapshot = snapshot,
                            onToggleVpn = ::toggleVpn,
                            onSelectServer = viewModel::selectServer,
                            onToggleAutoFailover = { enabled ->
                                viewModel.updateFailoverConfig { it.copy(enabled = enabled) }
                            },
                            onRefreshServers = viewModel::checkAllServers,
                            onOpenServers = { currentTab = MagicTab.SERVERS },
                        )
                        MagicTab.SERVERS -> ServersScreen(
                            snapshot = snapshot,
                            onSelectServer = viewModel::selectServer,
                            onCheckAll = viewModel::checkAllServers,
                            onPickFastest = viewModel::pickFastestServer,
                            onMovePriority = viewModel::moveServerPriority,
                            onAddServer = viewModel::addCustomServer,
                            onDeleteServer = viewModel::deleteCustomServer,
                        )
                        MagicTab.JOURNAL -> JournalScreen(
                            snapshot = snapshot,
                            onUpdateFailover = viewModel::updateFailoverConfig,
                            onThemeChanged = viewModel::setThemeMode,
                            onClearLogs = viewModel::clearLogs,
                        )
                    }
                }
            }
        }
    }
}
