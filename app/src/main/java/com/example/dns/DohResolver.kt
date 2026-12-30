package com.example.dns

import android.net.Uri
import com.example.model.DnsServerProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class DnsResolveResult(
    val responseBytes: ByteArray? = null,
    val latencyMs: Long = 0L,
    val endpointUsed: String = "",
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
) {
    val isSuccess: Boolean get() = responseBytes != null && responseBytes.size >= 12

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DnsResolveResult) return false
        return latencyMs == other.latencyMs &&
            endpointUsed == other.endpointUsed &&
            isBusy == other.isBusy &&
            errorMessage == other.errorMessage &&
            responseBytes.contentEquals(other.responseBytes)
    }

    override fun hashCode(): Int {
        var result = responseBytes?.contentHashCode() ?: 0
        result = 31 * result + latencyMs.hashCode()
        result = 31 * result + endpointUsed.hashCode()
        result = 31 * result + isBusy.hashCode()
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        return result
    }
}

/**
 * Real DNS-over-HTTPS (RFC 8484) resolver with bootstrap IP pinning
 * (so blocked DNS server hostnames resolve immediately) and optional
 * protected UDP-53 fallback.
 */
class DohResolver {

    private val dnsMessageMediaType = "application/dns-message".toMediaType()
    private val bootstrapMap = ConcurrentHashMap<String, List<String>>()

    private val customDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val mapped = bootstrapMap[hostname.lowercase()]
            if (!mapped.isNullOrEmpty()) {
                val parsed = mapped.mapNotNull { ip ->
                    runCatching { InetAddress.getByName(ip) }.getOrNull()
                }
                if (parsed.isNotEmpty()) {
                    // Combine bootstrap IPs with system lookup as fallback when available
                    return parsed
                }
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .dns(customDns)
        .connectTimeout(3200, TimeUnit.MILLISECONDS)
        .readTimeout(3200, TimeUnit.MILLISECONDS)
        .writeTimeout(3200, TimeUnit.MILLISECONDS)
        .callTimeout(4000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    fun registerBootstrapMappings(profiles: List<DnsServerProfile>) {
        profiles.forEach { profile ->
            if (profile.bootstrapIps.isNotEmpty()) {
                bootstrapMap[profile.host.lowercase()] = profile.bootstrapIps
                extractHost(profile.dohUrl)?.let { h ->
                    bootstrapMap[h.lowercase()] = profile.bootstrapIps
                }
                profile.fallbackDohUrls.forEach { url ->
                    extractHost(url)?.let { h ->
                        // Keep explicit magicinfo/magicdns mappings aligned
                        bootstrapMap.putIfAbsent(h.lowercase(), profile.bootstrapIps)
                    }
                }
            }
        }
    }

    suspend fun resolve(
        profile: DnsServerProfile,
        dnsQueryBytes: ByteArray,
        allowUdpFallback: Boolean,
        timeoutMs: Long = 3500L,
        protectSocket: ((DatagramSocket) -> Boolean)? = null,
    ): DnsResolveResult = withContext(Dispatchers.IO) {
        registerBootstrapMappings(listOf(profile))

        val endpoints = buildList {
            add(profile.dohUrl)
            addAll(profile.fallbackDohUrls.filter { it.isNotBlank() && it != profile.dohUrl })
        }

        val client = if (timeoutMs == 3500L) {
            baseClient
        } else {
            baseClient.newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs + 400L, TimeUnit.MILLISECONDS)
                .build()
        }

        var lastError: String? = null
        var sawBusy = false

        for (endpoint in endpoints) {
            val startNs = System.nanoTime()
            try {
                val request = Request.Builder()
                    .url(endpoint)
                    .header("Accept", "application/dns-message")
                    .header("Content-Type", "application/dns-message")
                    .post(dnsQueryBytes.toRequestBody(dnsMessageMediaType))
                    .build()

                client.newCall(request).execute().use { response ->
                    val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    when {
                        response.isSuccessful -> {
                            val bodyBytes = response.body?.bytes()
                            if (bodyBytes != null && bodyBytes.size >= 12) {
                                return@withContext DnsResolveResult(
                                    responseBytes = bodyBytes,
                                    latencyMs = rttMs,
                                    endpointUsed = extractEndpointLabel(endpoint),
                                )
                            } else {
                                lastError = "Пустой ответ от сервера"
                            }
                        }
                        response.code == 429 || response.code == 503 || response.code == 504 -> {
                            sawBusy = true
                            lastError = "Сервер занят (HTTP ${response.code})"
                        }
                        else -> {
                            lastError = "Ошибка HTTP ${response.code}"
                        }
                    }
                }
            } catch (e: IOException) {
                lastError = e.localizedMessage?.take(80) ?: "Таймаут соединения"
            } catch (e: Exception) {
                lastError = e.localizedMessage?.take(80) ?: "Ошибка DoH"
            }
        }

        if (allowUdpFallback && profile.udpFallbackIps.isNotEmpty()) {
            for (ip in profile.udpFallbackIps) {
                val udpResult = resolveViaUdp53(
                    ip = ip,
                    dnsQueryBytes = dnsQueryBytes,
                    timeoutMs = timeoutMs.coerceAtMost(2500L).toInt(),
                    protectSocket = protectSocket,
                )
                if (udpResult.isSuccess) {
                    return@withContext udpResult
                } else {
                    lastError = udpResult.errorMessage ?: lastError
                }
            }
        }

        DnsResolveResult(
            responseBytes = null,
            latencyMs = 0L,
            endpointUsed = extractEndpointLabel(profile.dohUrl),
            isBusy = sawBusy,
            errorMessage = lastError ?: "Сервер недоступен",
        )
    }

    suspend fun probeServer(
        profile: DnsServerProfile,
        allowUdpFallback: Boolean,
        timeoutMs: Long = 2800L,
    ): DnsResolveResult {
        val probePacket = DnsPacketCodec.buildProbeQuery("example.com")
        return resolve(
            profile = profile,
            dnsQueryBytes = probePacket,
            allowUdpFallback = allowUdpFallback,
            timeoutMs = timeoutMs,
        )
    }

    private fun resolveViaUdp53(
        ip: String,
        dnsQueryBytes: ByteArray,
        timeoutMs: Int,
        protectSocket: ((DatagramSocket) -> Boolean)?,
    ): DnsResolveResult {
        val startNs = System.nanoTime()
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            socket.soTimeout = timeoutMs
            protectSocket?.invoke(socket)
            val address = InetSocketAddress(InetAddress.getByName(ip), 53)
            socket.send(DatagramPacket(dnsQueryBytes, dnsQueryBytes.size, address))
            val buffer = ByteArray(1500)
            val responsePacket = DatagramPacket(buffer, buffer.size)
            socket.receive(responsePacket)
            val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val data = buffer.copyOf(responsePacket.length)
            if (data.size >= 12) {
                DnsResolveResult(
                    responseBytes = data,
                    latencyMs = rttMs,
                    endpointUsed = "$ip:53 (UDP)",
                )
            } else {
                DnsResolveResult(errorMessage = "Некорректный UDP-ответ")
            }
        } catch (e: Exception) {
            DnsResolveResult(errorMessage = e.localizedMessage?.take(60) ?: "UDP таймаут")
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun extractHost(url: String): String? {
        return runCatching { Uri.parse(url).host }.getOrNull()
    }

    private fun extractEndpointLabel(url: String): String {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return url
        val host = uri.host ?: return url
        val port = uri.port
        return if (port > 0 && port != 443) "$host:$port" else host
    }
}
