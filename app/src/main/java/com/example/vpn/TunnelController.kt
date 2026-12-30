package com.example.vpn

import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.net.Uri
import android.os.Build
import com.example.data.MagicTunnelStore
import com.example.dns.DnsResolveResult
import com.example.dns.DohResolver
import com.example.model.DefaultDnsServers
import com.example.model.DnsServerProfile
import com.example.model.FailoverConfig
import com.example.model.LatencyPoint
import com.example.model.LogType
import com.example.model.ServerHealth
import com.example.model.ServerStatus
import com.example.model.TunnelLogEntry
import com.example.model.TunnelState
import com.example.model.TunnelStats
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

data class TunnelSnapshot(
    val servers: List<DnsServerProfile> = DefaultDnsServers.list,
    val selectedServerId: String = DefaultDnsServers.MAGIC_DNS_ID,
    val healthMap: Map<String, ServerHealth> = emptyMap(),
    val tunnelState: TunnelState = TunnelState.DISCONNECTED,
    val stats: TunnelStats = TunnelStats(),
    val latencyHistory: List<LatencyPoint> = emptyList(),
    val failoverConfig: FailoverConfig = FailoverConfig(),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val logs: List<TunnelLogEntry> = emptyList(),
    val isCheckingAll: Boolean = false,
    val isLoaded: Boolean = false,
    val statusHint: String? = null,
) {
    val activeServer: DnsServerProfile
        get() = servers.firstOrNull { it.id == selectedServerId } ?: servers.first()

    val fastestServer: DnsServerProfile?
        get() = servers
            .mapNotNull { server ->
                val health = healthMap[server.id]
                val lat = health?.latencyMs
                if (health != null && (health.status == ServerStatus.ONLINE || health.status == ServerStatus.BUSY) && lat != null) {
                    server to lat
                } else {
                    null
                }
            }
            .minByOrNull { it.second }
            ?.first
}

class TunnelController(
    private val appContext: Context,
    private val store: MagicTunnelStore,
) {
    val resolver = DohResolver()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val logIdCounter = AtomicLong(System.currentTimeMillis())

    private val _state = MutableStateFlow(TunnelSnapshot())
    val state: StateFlow<TunnelSnapshot> = _state.asStateFlow()

    private var healthMonitorJob: Job? = null
    private var speedTickerJob: Job? = null
    private var lastFailoverTimestampMs: Long = 0L
    private var consecutiveHighLatency: Int = 0
    private var recentLatencies = ArrayDeque<Long>()

    private var lastTotalBytes: Long = TrafficStats.UNSUPPORTED.toLong()
    private var onNotificationUpdateRequested: (() -> Unit)? = null

    init {
        scope.launch {
            val saved = store.load()
            resolver.registerBootstrapMappings(saved.servers)
            val initialHealth = saved.servers.associate { it.id to ServerHealth(serverId = it.id) }
            _state.update {
                it.copy(
                    servers = saved.servers,
                    selectedServerId = saved.selectedServerId,
                    healthMap = initialHealth,
                    failoverConfig = saved.failoverConfig,
                    themeMode = saved.themeMode,
                    logs = saved.logs,
                    isLoaded = true,
                )
            }
            // Initial background ping of all DNS servers so users see live latency immediately
            checkAllServers(silent = true)
        }
    }

    fun attachNotificationCallback(callback: (() -> Unit)?) {
        onNotificationUpdateRequested = callback
    }

    fun startVpnService() {
        val intent = Intent(appContext, MagicTunnelVpnService::class.java).apply {
            action = MagicTunnelVpnService.ACTION_START
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
            } else {
                appContext.startService(intent)
            }
        } catch (e: Exception) {
            setTunnelError("Не удалось запустить VPN-сервис: ${e.localizedMessage ?: "ошибка"}")
        }
    }

    fun stopVpnService() {
        val intent = Intent(appContext, MagicTunnelVpnService::class.java).apply {
            action = MagicTunnelVpnService.ACTION_STOP
        }
        runCatching { appContext.startService(intent) }
        onTunnelDisconnected()
    }

    fun onTunnelConnecting() {
        _state.update {
            it.copy(
                tunnelState = TunnelState.CONNECTING,
                statusHint = "Подключение к ${it.activeServer.host}…",
            )
        }
    }

    fun onTunnelConnected() {
        val now = System.currentTimeMillis()
        recentLatencies.clear()
        consecutiveHighLatency = 0
        lastTotalBytes = readDeviceTotalBytes()
        _state.update {
            it.copy(
                tunnelState = TunnelState.CONNECTED,
                stats = TunnelStats(
                    connectedSinceMs = now,
                    activeEndpoint = it.activeServer.host,
                    lastLatencyMs = it.healthMap[it.activeServer.id]?.latencyMs,
                ),
                statusHint = null,
            )
        }
        appendLog(
            type = LogType.INFO,
            message = "Туннель запущен: ${_state.value.activeServer.name}",
            detail = _state.value.activeServer.dohUrl,
        )
        startMonitors()
        onNotificationUpdateRequested?.invoke()
    }

    fun onTunnelDisconnected() {
        stopMonitors()
        lastTotalBytes = TrafficStats.UNSUPPORTED.toLong()
        val wasConnected = _state.value.tunnelState != TunnelState.DISCONNECTED
        _state.update {
            it.copy(
                tunnelState = TunnelState.DISCONNECTED,
                stats = it.stats.copy(speedBytesPerSec = 0L, connectedSinceMs = null),
                statusHint = null,
            )
        }
        if (wasConnected) {
            appendLog(LogType.INFO, "Туннель отключён")
        }
    }

    fun setTunnelError(message: String) {
        stopMonitors()
        _state.update {
            it.copy(
                tunnelState = TunnelState.ERROR,
                statusHint = message,
            )
        }
        appendLog(LogType.ERROR, message)
    }

    fun clearStatusHint() {
        _state.update { it.copy(statusHint = null) }
    }

    fun showTransientHint(message: String) {
        _state.update { it.copy(statusHint = message) }
    }

    fun selectServer(serverId: String, reason: String? = null, isAutoFailover: Boolean = false) {
        val snapshot = _state.value
        val target = snapshot.servers.firstOrNull { it.id == serverId } ?: return
        val previous = snapshot.activeServer
        if (previous.id == target.id && !isAutoFailover) return

        consecutiveHighLatency = 0
        val isTunnelLive = snapshot.tunnelState == TunnelState.CONNECTED || snapshot.tunnelState == TunnelState.SWITCHING

        _state.update { current ->
            current.copy(
                selectedServerId = target.id,
                tunnelState = if (isTunnelLive) TunnelState.SWITCHING else current.tunnelState,
                stats = current.stats.copy(
                    activeEndpoint = target.host,
                    failoverCount = if (isAutoFailover) current.stats.failoverCount + 1 else current.stats.failoverCount,
                ),
            )
        }

        scope.launch {
            store.saveSelectedServerId(target.id)
        }

        val logType = if (isAutoFailover) LogType.FAILOVER else LogType.SWITCH
        val logMsg = if (isAutoFailover) {
            "Автопереключение: ${previous.name} → ${target.name}"
        } else {
            "Переключено на ${target.name}"
        }
        appendLog(
            type = logType,
            message = logMsg,
            detail = reason ?: target.host,
        )

        if (isAutoFailover) {
            val now = System.currentTimeMillis()
            val prevLat = snapshot.healthMap[target.id]?.latencyMs ?: 0L
            recordLatencyPoint(
                LatencyPoint(
                    timestampMs = now,
                    latencyMs = prevLat.coerceAtLeast(10L),
                    serverId = target.id,
                    isFailoverEvent = true,
                ),
            )
        }

        if (isTunnelLive) {
            scope.launch {
                val probe = probeSingleServer(target)
                _state.update { current ->
                    if (current.tunnelState == TunnelState.SWITCHING) {
                        current.copy(
                            tunnelState = TunnelState.CONNECTED,
                            stats = current.stats.copy(
                                lastLatencyMs = if (probe.isSuccess) probe.latencyMs else current.stats.lastLatencyMs,
                                activeEndpoint = probe.endpointUsed.ifBlank { target.host },
                            ),
                        )
                    } else {
                        current
                    }
                }
                onNotificationUpdateRequested?.invoke()
            }
        } else {
            scope.launch { probeSingleServer(target) }
        }
    }

    fun pickFastestServer() {
        val fastest = _state.value.fastestServer
        if (fastest != null) {
            selectServer(fastest.id, reason = "Выбран сервер с минимальным пингом")
        } else {
            checkAllServers(pickFastestAfter = true)
        }
    }

    fun checkAllServers(silent: Boolean = false, pickFastestAfter: Boolean = false) {
        if (_state.value.isCheckingAll) return
        scope.launch {
            _state.update { current ->
                val updatedMap = current.healthMap.toMutableMap()
                current.servers.forEach { s ->
                    val existing = updatedMap[s.id] ?: ServerHealth(serverId = s.id)
                    updatedMap[s.id] = existing.copy(status = ServerStatus.CHECKING)
                }
                current.copy(isCheckingAll = true, healthMap = updatedMap)
            }

            val servers = _state.value.servers
            servers.map { server ->
                async { probeSingleServer(server) }
            }.awaitAll()

            _state.update { it.copy(isCheckingAll = false) }

            val snapshot = _state.value
            val onlineCount = snapshot.healthMap.values.count {
                it.status == ServerStatus.ONLINE || it.status == ServerStatus.BUSY
            }
            val fastest = snapshot.fastestServer
            val fastestPing = fastest?.let { snapshot.healthMap[it.id]?.latencyMs }

            if (!silent) {
                appendLog(
                    type = LogType.CHECK,
                    message = "Проверка завершена: $onlineCount/${servers.size} доступно",
                    detail = if (fastest != null && fastestPing != null) {
                        "Быстрее всех: ${fastest.name} ($fastestPing мс)"
                    } else {
                        null
                    },
                )
            }

            if (pickFastestAfter && fastest != null) {
                selectServer(fastest.id, reason = "Автовыбор после теста ($fastestPing мс)")
            }
        }
    }

    suspend fun forwardDnsQuery(
        dnsPayload: ByteArray,
        bytesUp: Int,
        protectSocket: (DatagramSocket) -> Boolean,
    ): ByteArray? {
        val snapshot = _state.value
        val active = snapshot.activeServer
        val config = snapshot.failoverConfig

        val result = resolver.resolve(
            profile = active,
            dnsQueryBytes = dnsPayload,
            allowUdpFallback = config.allowUdpFallback,
            timeoutMs = if (config.enabled) 2600L else 3800L,
            protectSocket = protectSocket,
        )

        if (result.isSuccess && result.responseBytes != null) {
            recordQuerySuccess(active, result, bytesUp, result.responseBytes.size)
            return result.responseBytes
        }

        // Primary failed or busy — try immediate inline failover when enabled!
        recordQueryFailure(active, result, bytesUp)
        if (config.enabled) {
            val backup = findBestCandidateExcluding(active.id)
            if (backup != null) {
                val backupResult = resolver.resolve(
                    profile = backup,
                    dnsQueryBytes = dnsPayload,
                    allowUdpFallback = config.allowUdpFallback,
                    timeoutMs = 2800L,
                    protectSocket = protectSocket,
                )
                if (backupResult.isSuccess && backupResult.responseBytes != null) {
                    recordQuerySuccess(backup, backupResult, 0, backupResult.responseBytes.size)
                    maybeTriggerAutoFailover(
                        currentServer = active,
                        reason = result.errorMessage ?: "Сервер перегружен",
                        forceImmediate = true,
                        preferredCandidateId = backup.id,
                    )
                    return backupResult.responseBytes
                }
            }
        }
        return null
    }

    private suspend fun probeSingleServer(server: DnsServerProfile): DnsResolveResult {
        val config = _state.value.failoverConfig
        val result = resolver.probeServer(
            profile = server,
            allowUdpFallback = config.allowUdpFallback,
            timeoutMs = 2800L,
        )
        val now = System.currentTimeMillis()
        _state.update { current ->
            val prev = current.healthMap[server.id] ?: ServerHealth(serverId = server.id)
            val newHealth = if (result.isSuccess) {
                val isHighLatency = result.latencyMs >= config.maxLatencyMs
                ServerHealth(
                    serverId = server.id,
                    status = if (isHighLatency) ServerStatus.BUSY else ServerStatus.ONLINE,
                    latencyMs = result.latencyMs,
                    lastCheckedAtMs = now,
                    consecutiveFailures = 0,
                    lastError = if (isHighLatency) "Высокий пинг (${result.latencyMs} мс)" else null,
                    activeEndpointUsed = result.endpointUsed,
                )
            } else {
                ServerHealth(
                    serverId = server.id,
                    status = if (result.isBusy) ServerStatus.BUSY else ServerStatus.UNREACHABLE,
                    latencyMs = null,
                    lastCheckedAtMs = now,
                    consecutiveFailures = prev.consecutiveFailures + 1,
                    lastError = result.errorMessage ?: "Нет ответа",
                    activeEndpointUsed = result.endpointUsed,
                )
            }
            val newMap = current.healthMap.toMutableMap().apply { put(server.id, newHealth) }
            current.copy(healthMap = newMap)
        }

        if (server.id == _state.value.selectedServerId) {
            if (result.isSuccess) {
                recordLatencyPoint(
                    LatencyPoint(
                        timestampMs = now,
                        latencyMs = result.latencyMs,
                        serverId = server.id,
                    ),
                )
                updateAverageLatency(result.latencyMs)
                if (result.latencyMs >= config.maxLatencyMs) {
                    consecutiveHighLatency++
                } else {
                    consecutiveHighLatency = 0
                }
            }
            if (_state.value.tunnelState == TunnelState.CONNECTED && config.enabled) {
                val health = _state.value.healthMap[server.id]
                val shouldFailover = when {
                    result.isBusy -> true
                    !result.isSuccess && (health?.consecutiveFailures ?: 0) >= config.failureThreshold -> true
                    result.isSuccess && consecutiveHighLatency >= config.failureThreshold -> true
                    else -> false
                }
                if (shouldFailover) {
                    val reason = when {
                        result.isBusy -> result.errorMessage ?: "Сервер занят"
                        !result.isSuccess -> "${result.errorMessage ?: "Таймаут"} (${health?.consecutiveFailures} сбоя подряд)"
                        else -> "Высокая задержка: ${result.latencyMs} мс (порог ${config.maxLatencyMs} мс)"
                    }
                    maybeTriggerAutoFailover(server, reason, forceImmediate = false)
                }
            }
        }
        return result
    }

    private fun recordQuerySuccess(
        server: DnsServerProfile,
        result: DnsResolveResult,
        bytesUp: Int,
        bytesDown: Int,
    ) {
        val now = System.currentTimeMillis()
        val config = _state.value.failoverConfig
        updateAverageLatency(result.latencyMs)
        recordLatencyPoint(
            LatencyPoint(
                timestampMs = now,
                latencyMs = result.latencyMs,
                serverId = server.id,
            ),
        )
        _state.update { current ->
            val newMap = current.healthMap.toMutableMap()
            newMap[server.id] = ServerHealth(
                serverId = server.id,
                status = if (result.latencyMs >= config.maxLatencyMs) ServerStatus.BUSY else ServerStatus.ONLINE,
                latencyMs = result.latencyMs,
                lastCheckedAtMs = now,
                consecutiveFailures = 0,
                activeEndpointUsed = result.endpointUsed,
            )
            current.copy(
                healthMap = newMap,
                stats = current.stats.copy(
                    queriesResolved = current.stats.queriesResolved + 1,
                    bytesUp = current.stats.bytesUp + bytesUp,
                    bytesDown = current.stats.bytesDown + bytesDown,
                    lastLatencyMs = result.latencyMs,
                    averageLatencyMs = computeAverageLatency(),
                    activeEndpoint = result.endpointUsed.ifBlank { server.host },
                ),
            )
        }
        if (server.id == _state.value.selectedServerId) {
            if (result.latencyMs >= config.maxLatencyMs) {
                consecutiveHighLatency++
                if (config.enabled && consecutiveHighLatency >= config.failureThreshold) {
                    maybeTriggerAutoFailover(
                        currentServer = server,
                        reason = "Пинг ${result.latencyMs} мс превышает порог ${config.maxLatencyMs} мс",
                        forceImmediate = false,
                    )
                }
            } else {
                consecutiveHighLatency = 0
            }
        }
    }

    private fun recordQueryFailure(server: DnsServerProfile, result: DnsResolveResult, bytesUp: Int) {
        val now = System.currentTimeMillis()
        _state.update { current ->
            val prev = current.healthMap[server.id] ?: ServerHealth(serverId = server.id)
            val newMap = current.healthMap.toMutableMap()
            newMap[server.id] = prev.copy(
                status = if (result.isBusy) ServerStatus.BUSY else ServerStatus.UNREACHABLE,
                lastCheckedAtMs = now,
                consecutiveFailures = prev.consecutiveFailures + 1,
                lastError = result.errorMessage,
            )
            current.copy(
                healthMap = newMap,
                stats = current.stats.copy(
                    queriesFailed = current.stats.queriesFailed + 1,
                    bytesUp = current.stats.bytesUp + bytesUp,
                ),
            )
        }
    }

    private fun maybeTriggerAutoFailover(
        currentServer: DnsServerProfile,
        reason: String,
        forceImmediate: Boolean,
        preferredCandidateId: String? = null,
    ) {
        val now = System.currentTimeMillis()
        if (!forceImmediate && (now - lastFailoverTimestampMs) < FAILOVER_COOLDOWN_MS) return
        val candidateId = preferredCandidateId ?: findBestCandidateExcluding(currentServer.id)?.id ?: return
        if (candidateId == currentServer.id) return
        lastFailoverTimestampMs = now
        selectServer(candidateId, reason = reason, isAutoFailover = true)
    }

    private fun findBestCandidateExcluding(excludedId: String): DnsServerProfile? {
        val snapshot = _state.value
        val others = snapshot.servers.filter { it.id != excludedId }
        if (others.isEmpty()) return null

        val current = snapshot.servers.firstOrNull { it.id == excludedId }
        // First priority: explicit mirror (e.g. dns.magicdns.ru <-> api.magicinfo.art) if healthy
        val mirror = others.firstOrNull {
            it.isAlternativeOf == excludedId || (current?.isAlternativeOf == it.id)
        }
        val mirrorHealth = mirror?.let { snapshot.healthMap[it.id] }
        if (mirror != null && mirrorHealth?.status == ServerStatus.ONLINE) {
            return mirror
        }

        // Second priority: best ONLINE server by priority order & reasonable latency
        val onlineBySpeed = others
            .mapNotNull { server ->
                val h = snapshot.healthMap[server.id]
                if (h?.status == ServerStatus.ONLINE && h.latencyMs != null) server to h.latencyMs else null
            }
            .minByOrNull { it.second }
            ?.first
        if (onlineBySpeed != null) return onlineBySpeed

        // Third priority: any BUSY server (still responds) before UNREACHABLE
        val busyFallback = others.firstOrNull { snapshot.healthMap[it.id]?.status == ServerStatus.BUSY }
        if (busyFallback != null) return busyFallback

        // Last resort: mirror if present, otherwise next in priority order
        return mirror ?: others.firstOrNull()
    }

    private fun startMonitors() {
        stopMonitors()
        speedTickerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val currentTotal = readDeviceTotalBytes()
                val speed = if (currentTotal >= 0L && lastTotalBytes >= 0L && currentTotal >= lastTotalBytes) {
                    currentTotal - lastTotalBytes
                } else {
                    0L
                }
                lastTotalBytes = currentTotal
                _state.update { it.copy(stats = it.stats.copy(speedBytesPerSec = speed)) }
                onNotificationUpdateRequested?.invoke()
            }
        }

        healthMonitorJob = scope.launch {
            while (isActive) {
                val intervalMs = (_state.value.failoverConfig.checkIntervalSeconds.coerceIn(5, 120)) * 1000L
                delay(intervalMs)
                if (_state.value.tunnelState == TunnelState.CONNECTED) {
                    val active = _state.value.activeServer
                    probeSingleServer(active)
                    // Background-check other servers too so failover knows the freshest backup
                    _state.value.servers
                        .filter { it.id != active.id }
                        .forEach { backup ->
                            launch { probeSingleServer(backup) }
                        }
                }
            }
        }
    }

    private fun stopMonitors() {
        healthMonitorJob?.cancel()
        healthMonitorJob = null
        speedTickerJob?.cancel()
        speedTickerJob = null
    }

    private fun readDeviceTotalBytes(): Long {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx == TrafficStats.UNSUPPORTED.toLong() || tx == TrafficStats.UNSUPPORTED.toLong()) {
            return TrafficStats.UNSUPPORTED.toLong()
        }
        return rx + tx
    }

    private fun updateAverageLatency(sample: Long) {
        synchronized(recentLatencies) {
            if (recentLatencies.size >= 16) recentLatencies.removeFirst()
            recentLatencies.addLast(sample)
        }
    }

    private fun computeAverageLatency(): Long? {
        synchronized(recentLatencies) {
            if (recentLatencies.isEmpty()) return null
            return recentLatencies.sum() / recentLatencies.size
        }
    }

    private fun recordLatencyPoint(point: LatencyPoint) {
        _state.update { current ->
            val next = (current.latencyHistory + point).takeLast(MAX_LATENCY_POINTS)
            current.copy(latencyHistory = next)
        }
    }

    // ---- Server Management ----

    fun addCustomServer(name: String, dohUrlRaw: String, bootstrapIpsRaw: String, region: String): String? {
        val cleanName = name.trim()
        val cleanUrl = dohUrlRaw.trim().let {
            if (it.startsWith("https://")) it else "https://$it"
        }
        val parsedUri = runCatching { Uri.parse(cleanUrl) }.getOrNull()
        val host = parsedUri?.host
        if (cleanName.isEmpty()) return "Введите название сервера"
        if (host.isNullOrBlank() || !host.contains('.')) return "Введите корректный HTTPS DoH URL"

        val finalUrl = if (parsedUri.path.isNullOrEmpty() || parsedUri.path == "/") {
            "${cleanUrl.trimEnd('/')}/dns-query"
        } else {
            cleanUrl
        }
        val ips = bootstrapIpsRaw
            .split(',', ';', ' ')
            .map { it.trim() }
            .filter { it.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$""")) }

        val newServer = DnsServerProfile(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            subtitle = "Пользовательский DoH-сервер",
            host = host,
            dohUrl = finalUrl,
            bootstrapIps = ips,
            udpFallbackIps = ips,
            region = region.trim().ifEmpty { "Свой" },
            badge = "Custom",
            isCustom = true,
        )

        resolver.registerBootstrapMappings(listOf(newServer))
        _state.update { current ->
            val updated = current.servers + newServer
            val map = current.healthMap.toMutableMap().apply { put(newServer.id, ServerHealth(newServer.id)) }
            current.copy(servers = updated, healthMap = map)
        }
        scope.launch {
            store.saveServers(_state.value.servers)
            probeSingleServer(newServer)
        }
        appendLog(LogType.INFO, "Добавлен сервер: $cleanName", finalUrl)
        return null
    }

    fun deleteCustomServer(serverId: String) {
        val snapshot = _state.value
        val target = snapshot.servers.firstOrNull { it.id == serverId } ?: return
        if (!target.isCustom) return
        val remaining = snapshot.servers.filterNot { it.id == serverId }
        if (remaining.isEmpty()) return

        val nextSelected = if (snapshot.selectedServerId == serverId) remaining.first().id else snapshot.selectedServerId
        _state.update {
            val map = it.healthMap.toMutableMap().apply { remove(serverId) }
            it.copy(servers = remaining, selectedServerId = nextSelected, healthMap = map)
        }
        scope.launch {
            store.saveServers(remaining)
            store.saveSelectedServerId(nextSelected)
        }
        appendLog(LogType.INFO, "Удалён сервер: ${target.name}")
    }

    fun moveServerPriority(serverId: String, moveUp: Boolean) {
        val list = _state.value.servers.toMutableList()
        val index = list.indexOfFirst { it.id == serverId }
        if (index == -1) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in list.indices) return
        val item = list.removeAt(index)
        list.add(targetIndex, item)
        _state.update { it.copy(servers = list) }
        scope.launch { store.saveServers(list) }
    }

    // ---- Config & Logs ----

    fun updateFailoverConfig(transform: (FailoverConfig) -> FailoverConfig) {
        val next = transform(_state.value.failoverConfig)
        _state.update { it.copy(failoverConfig = next) }
        scope.launch { store.saveFailoverConfig(next) }
    }

    fun setThemeMode(mode: ThemeMode) {
        _state.update { it.copy(themeMode = mode) }
        scope.launch { store.saveThemeMode(mode) }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
        scope.launch { store.saveLogs(emptyList()) }
    }

    private fun appendLog(type: LogType, message: String, detail: String? = null) {
        val entry = TunnelLogEntry(
            id = logIdCounter.incrementAndGet(),
            timestampMs = System.currentTimeMillis(),
            type = type,
            message = message,
            detail = detail,
        )
        _state.update { current ->
            val updated = (listOf(entry) + current.logs).take(MAX_LOGS)
            scope.launch { store.saveLogs(updated) }
            current.copy(logs = updated)
        }
    }

    companion object {
        private const val MAX_LATENCY_POINTS = 28
        private const val MAX_LOGS = 80
        private const val FAILOVER_COOLDOWN_MS = 8000L
    }
}
