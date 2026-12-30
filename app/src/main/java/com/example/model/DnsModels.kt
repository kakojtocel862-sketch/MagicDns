package com.example.model

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class DnsServerProfile(
    val id: String,
    val name: String,
    val subtitle: String,
    val host: String,
    val dohUrl: String,
    val fallbackDohUrls: List<String> = emptyList(),
    val bootstrapIps: List<String> = emptyList(),
    val udpFallbackIps: List<String> = emptyList(),
    val region: String,
    val badge: String,
    val isCustom: Boolean = false,
    val isAlternativeOf: String? = null,
)

enum class ServerStatus(val labelRu: String) {
    UNKNOWN("Не проверен"),
    CHECKING("Проверка…"),
    ONLINE("Онлайн"),
    BUSY("Загружен"),
    UNREACHABLE("Недоступен"),
}

data class ServerHealth(
    val serverId: String,
    val status: ServerStatus = ServerStatus.UNKNOWN,
    val latencyMs: Long? = null,
    val lastCheckedAtMs: Long = 0L,
    val consecutiveFailures: Int = 0,
    val lastError: String? = null,
    val activeEndpointUsed: String? = null,
)

enum class TunnelState(val labelRu: String) {
    DISCONNECTED("Отключено"),
    CONNECTING("Подключение…"),
    CONNECTED("Защищено"),
    SWITCHING("Переключение…"),
    ERROR("Ошибка"),
}

@JsonClass(generateAdapter = true)
data class FailoverConfig(
    val enabled: Boolean = true,
    val maxLatencyMs: Long = 450L,
    val failureThreshold: Int = 2,
    val checkIntervalSeconds: Int = 20,
    val allowUdpFallback: Boolean = true,
)

enum class LogType(val labelRu: String) {
    INFO("Инфо"),
    SWITCH("Переключение"),
    FAILOVER("Автопереход"),
    ERROR("Ошибка"),
    CHECK("Тест"),
}

@JsonClass(generateAdapter = true)
data class TunnelLogEntry(
    val id: Long,
    val timestampMs: Long,
    val type: LogType,
    val message: String,
    val detail: String? = null,
)

data class LatencyPoint(
    val timestampMs: Long,
    val latencyMs: Long,
    val serverId: String,
    val isFailoverEvent: Boolean = false,
)

data class TunnelStats(
    val queriesResolved: Long = 0L,
    val queriesFailed: Long = 0L,
    val bytesUp: Long = 0L,
    val bytesDown: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val lastLatencyMs: Long? = null,
    val averageLatencyMs: Long? = null,
    val connectedSinceMs: Long? = null,
    val activeEndpoint: String? = null,
    val failoverCount: Int = 0,
)

object DefaultDnsServers {
    const val MAGIC_DNS_ID = "magicdns_primary"
    const val MAGIC_INFO_ALT_ID = "magicdns_alt"
    const val GEOHIDE_ID = "geohide"
    const val DNS_AI_ID = "dns_ai"
    const val CLOUDFLARE_WARP_ID = "cloudflare_warp"

    val list: List<DnsServerProfile> = listOf(
        DnsServerProfile(
            id = MAGIC_DNS_ID,
            name = "MagicDNS",
            subtitle = "Основной Smart DNS (резерв: api.magicinfo.art)",
            host = "dns.magicdns.ru",
            dohUrl = "https://dns.magicdns.ru/dns-query",
            fallbackDohUrls = listOf(
                "https://dns.magicdns.ru:8443/dns-query",
                "https://api.magicinfo.art/dns-query",
            ),
            bootstrapIps = listOf("217.144.190.216", "109.120.187.249"),
            udpFallbackIps = listOf("217.144.190.216", "109.120.187.249"),
            region = "DE / FI",
            badge = "Smart DNS",
        ),
        DnsServerProfile(
            id = MAGIC_INFO_ALT_ID,
            name = "MagicInfo (Альтернатива)",
            subtitle = "Альтернативный шлюз для MagicDNS",
            host = "api.magicinfo.art",
            dohUrl = "https://api.magicinfo.art/dns-query",
            fallbackDohUrls = listOf("https://dns.magicdns.ru:8443/dns-query"),
            bootstrapIps = listOf("217.144.190.216", "109.120.187.249"),
            udpFallbackIps = listOf("109.120.187.249", "217.144.190.216"),
            region = "EU Зеркало",
            badge = "Зеркало",
            isAlternativeOf = MAGIC_DNS_ID,
        ),
        DnsServerProfile(
            id = GEOHIDE_ID,
            name = "GeoHide DNS",
            subtitle = "Обход гео-ограничений через DoH",
            host = "dns.geohide.ru",
            dohUrl = "https://dns.geohide.ru/dns-query",
            fallbackDohUrls = listOf(
                "https://dns.geohide.ru:8443/dns-query",
                "https://dns.geohide.ru:444/dns-query",
            ),
            bootstrapIps = listOf("45.155.204.190", "37.230.192.51"),
            udpFallbackIps = listOf("45.155.204.190", "37.230.192.51"),
            region = "EU / US",
            badge = "GeoHide",
        ),
        DnsServerProfile(
            id = DNS_AI_ID,
            name = "DNS-AI",
            subtitle = "Зашифрованный DoH для AI-сервисов",
            host = "dns.dns-ai.ru",
            dohUrl = "https://dns.dns-ai.ru/dns-query",
            fallbackDohUrls = emptyList(),
            bootstrapIps = listOf("45.15.184.29", "46.29.165.153"),
            udpFallbackIps = listOf("45.15.184.29", "46.29.165.153"),
            region = "Европа",
            badge = "AI DNS",
        ),
        DnsServerProfile(
            id = CLOUDFLARE_WARP_ID,
            name = "Cloudflare (WARP DNS)",
            subtitle = "Глобальный Anycast DNS-over-HTTPS 1.1.1.1",
            host = "cloudflare-dns.com",
            dohUrl = "https://cloudflare-dns.com/dns-query",
            fallbackDohUrls = listOf("https://1.1.1.1/dns-query", "https://1.0.0.1/dns-query"),
            bootstrapIps = listOf("1.1.1.1", "1.0.0.1"),
            udpFallbackIps = listOf("1.1.1.1", "1.0.0.1"),
            region = "Anycast",
            badge = "WARP 1.1.1.1",
        ),
    )
}
