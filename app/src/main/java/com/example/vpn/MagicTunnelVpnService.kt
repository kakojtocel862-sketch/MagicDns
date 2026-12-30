package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MagicTunnelApp
import com.example.MainActivity
import com.example.R
import com.example.dns.DnsPacketCodec
import com.example.model.TunnelState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

/**
 * Real local DNS VPN service (Android VpnService).
 * Routes all DNS queries destined for virtual DNS 10.111.222.2 into the TUN,
 * resolves them over encrypted DoH (RFC 8484) via the active server profile
 * (with automatic failover when busy/unreachable), and writes valid IPv4/UDP
 * DNS responses back to the TUN interface.
 */
class MagicTunnelVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var vpnInterface: ParcelFileDescriptor? = null
    private var tunnelJob: Job? = null
    private val writeMutex = Mutex()
    private lateinit var controller: TunnelController

    override fun onCreate() {
        super.onCreate()
        controller = (application as MagicTunnelApp).tunnelController
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                startForegroundWithNotification()
                if (vpnInterface == null) {
                    startTunnel()
                } else {
                    updateNotification()
                }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        super.onRevoke()
        stopTunnel()
    }

    override fun onDestroy() {
        stopTunnelInternal(updateState = true)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startTunnel() {
        controller.onTunnelConnecting()
        val snapshot = controller.state.value
        val activeName = snapshot.activeServer.name

        val builder = Builder()
            .setSession("MagicTunnel — $activeName")
            .setMtu(1500)
            .addAddress(TUN_ADDRESS, 30)
            .addDnsServer(VIRTUAL_DNS_ADDRESS)
            .addRoute(VIRTUAL_DNS_ADDRESS, 32)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        // Prevent MagicTunnel's own DoH & latency checks from looping back into the TUN
        runCatching { builder.addDisallowedApplication(packageName) }

        val pfd = try {
            builder.establish()
        } catch (e: Exception) {
            controller.setTunnelError("Не удалось создать TUN-интерфейс: ${e.localizedMessage ?: "ошибка"}")
            stopSelf()
            return
        }

        if (pfd == null) {
            controller.setTunnelError("Система отклонила запуск VPN-туннеля")
            stopSelf()
            return
        }

        vpnInterface = pfd
        controller.attachNotificationCallback { updateNotification() }
        controller.onTunnelConnected()
        updateNotification()

        tunnelJob = serviceScope.launch {
            runPacketLoop(pfd)
        }
    }

    private suspend fun runPacketLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val buffer = ByteArray(32767)

        try {
            while (serviceScope.isActive && vpnInterface != null) {
                val readLength = input.read(buffer)
                if (readLength < 0) break
                if (readLength == 0) continue

                val parsed = DnsPacketCodec.parseIpv4UdpDnsQuery(buffer, readLength) ?: continue
                val packetCopySize = readLength

                // Resolve DNS queries concurrently so one slow lookup never blocks other apps
                serviceScope.launch {
                    val upstreamResponse = controller.forwardDnsQuery(
                        dnsPayload = parsed.dnsPayload,
                        bytesUp = packetCopySize,
                        protectSocket = { socket -> protect(socket) },
                    ) ?: DnsPacketCodec.buildServFailResponse(parsed.dnsPayload)
                        ?: return@launch

                    val replyPacket = DnsPacketCodec.buildIpv4UdpDnsResponse(parsed, upstreamResponse)
                    writeMutex.withLock {
                        if (vpnInterface != null) {
                            runCatching {
                                output.write(replyPacket)
                                output.flush()
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Stream closed normally during disconnect
        } finally {
            runCatching { input.close() }
            runCatching { output.close() }
        }
    }

    private fun stopTunnel() {
        stopTunnelInternal(updateState = true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopTunnelInternal(updateState: Boolean) {
        controller.attachNotificationCallback(null)
        tunnelJob?.cancel()
        tunnelJob = null
        val pfd = vpnInterface
        vpnInterface = null
        runCatching { pfd?.close() }
        if (updateState) {
            controller.onTunnelDisconnected()
        }
    }

    private fun startForegroundWithNotification() {
        val notification = buildNotification()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val snapshot = controller.state.value
        val active = snapshot.activeServer
        val pingText = snapshot.stats.lastLatencyMs?.let { "$it мс" } ?: "—"
        val speedText = formatSpeedShort(snapshot.stats.speedBytesPerSec)

        val title = when (snapshot.tunnelState) {
            TunnelState.SWITCHING -> getString(R.string.vpn_notification_title_switching)
            TunnelState.CONNECTING -> getString(R.string.status_connecting)
            else -> getString(R.string.vpn_notification_title_connected)
        }
        val text = "${active.name} · $pingText · $speedText"

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MagicTunnelVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tunnel_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .addAction(
                R.drawable.ic_tunnel_notif,
                getString(R.string.vpn_notification_action_disconnect),
                stopIntent,
            )
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun formatSpeedShort(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1_048_576L -> String.format(Locale.US, "%.1f МБ/с", bytesPerSec / 1_048_576.0)
            bytesPerSec >= 1024L -> String.format(Locale.US, "%.0f КБ/с", bytesPerSec / 1024.0)
            else -> "$bytesPerSec Б/с"
        }
    }

    companion object {
        const val ACTION_START = "com.example.vpn.ACTION_START"
        const val ACTION_STOP = "com.example.vpn.ACTION_STOP"
        private const val CHANNEL_ID = "magictunnel_vpn_channel"
        private const val NOTIFICATION_ID = 4201
        private const val TUN_ADDRESS = "10.111.222.1"
        private const val VIRTUAL_DNS_ADDRESS = "10.111.222.2"
    }
}
