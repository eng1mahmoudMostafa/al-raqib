package org.alraqib

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.Handler
import android.os.Looper
import android.database.ContentObserver
import android.provider.Settings
import android.system.OsConstants
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class GuardianVpn : VpnService() {
    companion object {
        @Volatile internal var running = false
            private set
    }

    private val workers = ThreadPoolExecutor(3, 3, 0L, TimeUnit.SECONDS, ArrayBlockingQueue(48))
    private val writes = Any()
    private val main = Handler(Looper.getMainLooper())
    private var enabledBefore = false
    private var wasEstablished = false
    private var monitoring = false
    private val settingsWatch = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            val enabled = accessibilityEnabled(this@GuardianVpn)
            val removed = enabledBefore && !enabled
            enabledBefore = enabled
            if (removed) Tamper.observedRemoval(this@GuardianVpn)
        }
    }
    private var reader: Thread? = null
    private var tun: ParcelFileDescriptor? = null
    @Volatile private var stopping = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (reader != null) return START_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("vpn", getString(R.string.vpn_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(83, Notification.Builder(this, "vpn")
            .setContentTitle(getString(R.string.vpn_active)).setContentText(getString(R.string.vpn_limited))
            .setSmallIcon(android.R.drawable.ic_lock_lock).setContentIntent(open).setOngoing(true).build())
        val descriptor = try {
            Builder().setSession(getString(R.string.app_name)).setMtu(1500)
                .addAddress("10.172.96.2", 32).addDnsServer("10.172.96.53")
                .addRoute("10.172.96.53", 32).allowFamily(OsConstants.AF_INET6)
                .setBlocking(true).establish()
        } catch (_: RuntimeException) { null }
        if (descriptor == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        DnsDiagnostics.reset()
        tun = descriptor
        wasEstablished = true
        enabledBefore = accessibilityEnabled(this)
        contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            false, settingsWatch)
        monitoring = true
        reader = Thread({ readTunnel(descriptor) }, "guardian-tun").apply { start() }
        return START_STICKY
    }

    private fun readTunnel(descriptor: ParcelFileDescriptor) {
        try {
            Hosts.init(this)
            if (stopping) return
            val input = FileInputStream(descriptor.fileDescriptor)
            val output = FileOutputStream(descriptor.fileDescriptor)
            val packet = ByteArray(1500)
            running = true
            while (!stopping) {
                val n = input.read(packet)
                if (n < 0) break
                DnsDiagnostics.packets.incrementAndGet()
                val request = DnsWire.parse(packet, n) ?: continue
                DnsDiagnostics.accepted.incrementAndGet()
                val blocked = Hosts.match(request.q.name)
                if (blocked != null) {
                    DnsDiagnostics.filtered.incrementAndGet()
                    reply(output, request, DnsWire.sink(request))
                    if (blocked != "alraqib-test.example") Strikes.record(this, blocked)
                    continue
                }
                try {
                    workers.execute {
                        val answer = runCatching { forward(request) }.getOrNull()
                        if (answer == null) DnsDiagnostics.failed.incrementAndGet() else DnsDiagnostics.forwarded.incrementAndGet()
                        reply(output, request, answer ?: DnsWire.local(request, 2))
                    }
                } catch (_: RejectedExecutionException) {
                    DnsDiagnostics.failed.incrementAndGet()
                    reply(output, request, DnsWire.local(request, 2))
                }
            }
        } catch (_: Exception) {
            if (!stopping) stopSelf()
        } finally {
            running = false
            if (!stopping) stopSelf()
        }
    }

    private fun reply(out: FileOutputStream, request: DnsWire.Request, answer: ByteArray) {
        synchronized(writes) {
            if (!stopping) try { out.write(DnsWire.packet(request, answer)) }
            catch (_: java.io.IOException) { if (!stopping) stopSelf() }
        }
    }

    @Suppress("DEPRECATION")
    private fun forward(request: DnsWire.Request): ByteArray? {
        if (stopping) return null
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val active = connectivity.activeNetwork
        val candidates = (listOfNotNull(active) + connectivity.allNetworks).distinct()
            .mapNotNull { network ->
                val caps = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return@mapNotNull null
                val links = connectivity.getLinkProperties(network) ?: return@mapNotNull null
                Triple(network, links, (if (network == active) 2 else 0) +
                    (if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) 1 else 0))
            }.sortedByDescending { it.third }
        // Use only DNS advertised by the chosen underlying network. No hard-coded public resolver.
        // Do not silently downgrade an active Android Private DNS connection to cleartext.
        val (network, links) = candidates.firstOrNull() ?: return null
        if (links.isPrivateDnsActive) return null
        val virtual = InetAddress.getByAddress(DnsWire.virtualDns)
        val resolvers = if (ResolverSetting.enabled(this)) listOf(InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)))
            else links.dnsServers.filterNot { it == virtual || it.isLoopbackAddress }.take(2)
        for (resolver in resolvers) {
            try {
                DatagramSocket(null).use { socket ->
                    if (!protect(socket)) return null
                    socket.bind(InetSocketAddress(0))
                    network.bindSocket(socket)
                    socket.connect(InetSocketAddress(resolver, 53))
                    socket.soTimeout = 1200
                    socket.send(DatagramPacket(request.dns, request.dns.size))
                    val data = ByteArray(DnsWire.MAX_DNS + 1)
                    val reply = DatagramPacket(data, data.size)
                    socket.receive(reply)
                    if (reply.length <= DnsWire.MAX_DNS) {
                        val message = data.copyOf(reply.length)
                        if (DnsWire.validUpstream(request, message)) return message
                    }
                }
            } catch (_: java.io.IOException) { /* Try the other DNS server on this network. */ }
            catch (_: SecurityException) { return null }
        }
        return null
    }

    override fun onRevoke() {
        main.post {
            if (wasEstablished && !stopping) Tamper.observedRemoval(this)
            stopSelf()
        }
        // The base implementation stops the service immediately; do that from the main-thread callback instead.
    }

    override fun onDestroy() {
        stopping = true
        running = false
        if (monitoring) contentResolver.unregisterContentObserver(settingsWatch)
        try { tun?.close() } catch (_: java.io.IOException) { }
        reader?.interrupt()
        workers.shutdownNow()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
