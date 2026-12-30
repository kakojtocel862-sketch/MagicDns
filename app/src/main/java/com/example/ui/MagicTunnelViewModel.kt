package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.MagicTunnelApp
import com.example.model.FailoverConfig
import com.example.ui.theme.ThemeMode
import com.example.vpn.TunnelSnapshot
import kotlinx.coroutines.flow.StateFlow

class MagicTunnelViewModel(application: Application) : AndroidViewModel(application) {
    private val controller = (application as MagicTunnelApp).tunnelController

    val uiState: StateFlow<TunnelSnapshot> = controller.state

    fun startVpn() = controller.startVpnService()
    fun stopVpn() = controller.stopVpnService()
    fun selectServer(serverId: String) = controller.selectServer(serverId)
    fun pickFastestServer() = controller.pickFastestServer()
    fun checkAllServers() = controller.checkAllServers(silent = false)
    fun moveServerPriority(serverId: String, moveUp: Boolean) = controller.moveServerPriority(serverId, moveUp)
    fun addCustomServer(name: String, dohUrl: String, bootstrapIps: String, region: String): String? =
        controller.addCustomServer(name, dohUrl, bootstrapIps, region)
    fun deleteCustomServer(serverId: String) = controller.deleteCustomServer(serverId)
    fun updateFailoverConfig(transform: (FailoverConfig) -> FailoverConfig) = controller.updateFailoverConfig(transform)
    fun setThemeMode(mode: ThemeMode) = controller.setThemeMode(mode)
    fun clearLogs() = controller.clearLogs()
    fun clearHint() = controller.clearStatusHint()
    fun showHint(message: String) = controller.showTransientHint(message)
}
