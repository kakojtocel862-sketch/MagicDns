package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.DefaultDnsServers
import com.example.model.DnsServerProfile
import com.example.model.FailoverConfig
import com.example.model.TunnelLogEntry
import com.example.ui.theme.ThemeMode
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.flow.first

private val Context.magicTunnelDataStore: DataStore<Preferences> by preferencesDataStore(name = "magictunnel_prefs")

data class PersistedAppData(
    val servers: List<DnsServerProfile>,
    val selectedServerId: String,
    val failoverConfig: FailoverConfig,
    val themeMode: ThemeMode,
    val logs: List<TunnelLogEntry>,
)

class MagicTunnelStore(private val context: Context) {

    private val moshi: Moshi = Moshi.Builder().build()
    private val serverListType = Types.newParameterizedType(List::class.java, DnsServerProfile::class.java)
    private val serverListAdapter = moshi.adapter<List<DnsServerProfile>>(serverListType)
    private val failoverAdapter = moshi.adapter(FailoverConfig::class.java)
    private val logListType = Types.newParameterizedType(List::class.java, TunnelLogEntry::class.java)
    private val logListAdapter = moshi.adapter<List<TunnelLogEntry>>(logListType)

    private object Keys {
        val SERVERS_JSON = stringPreferencesKey("servers_json")
        val SELECTED_SERVER_ID = stringPreferencesKey("selected_server_id")
        val FAILOVER_CONFIG_JSON = stringPreferencesKey("failover_config_json")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LOGS_JSON = stringPreferencesKey("logs_json")
    }

    suspend fun load(): PersistedAppData {
        val prefs = context.magicTunnelDataStore.data.first()
        val servers = prefs[Keys.SERVERS_JSON]?.let { json ->
            runCatching { serverListAdapter.fromJson(json) }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: DefaultDnsServers.list

        val selectedId = prefs[Keys.SELECTED_SERVER_ID]
            ?.takeIf { id -> servers.any { it.id == id } }
            ?: servers.first().id

        val config = prefs[Keys.FAILOVER_CONFIG_JSON]?.let { json ->
            runCatching { failoverAdapter.fromJson(json) }.getOrNull()
        } ?: FailoverConfig()

        val themeMode = prefs[Keys.THEME_MODE]?.let { name ->
            runCatching { ThemeMode.valueOf(name) }.getOrNull()
        } ?: ThemeMode.DARK

        val logs = prefs[Keys.LOGS_JSON]?.let { json ->
            runCatching { logListAdapter.fromJson(json) }.getOrNull()
        } ?: emptyList()

        return PersistedAppData(
            servers = servers,
            selectedServerId = selectedId,
            failoverConfig = config,
            themeMode = themeMode,
            logs = logs.take(MAX_PERSISTED_LOGS),
        )
    }

    suspend fun saveServers(servers: List<DnsServerProfile>) {
        val json = runCatching { serverListAdapter.toJson(servers) }.getOrNull() ?: return
        context.magicTunnelDataStore.edit { it[Keys.SERVERS_JSON] = json }
    }

    suspend fun saveSelectedServerId(id: String) {
        context.magicTunnelDataStore.edit { it[Keys.SELECTED_SERVER_ID] = id }
    }

    suspend fun saveFailoverConfig(config: FailoverConfig) {
        val json = runCatching { failoverAdapter.toJson(config) }.getOrNull() ?: return
        context.magicTunnelDataStore.edit { it[Keys.FAILOVER_CONFIG_JSON] = json }
    }

    suspend fun saveThemeMode(mode: ThemeMode) {
        context.magicTunnelDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun saveLogs(logs: List<TunnelLogEntry>) {
        val json = runCatching { logListAdapter.toJson(logs.take(MAX_PERSISTED_LOGS)) }.getOrNull() ?: return
        context.magicTunnelDataStore.edit { it[Keys.LOGS_JSON] = json }
    }

    companion object {
        private const val MAX_PERSISTED_LOGS = 80
    }
}
