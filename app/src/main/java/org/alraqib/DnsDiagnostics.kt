package org.alraqib

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicLong

internal object DnsDiagnostics {
    val packets = AtomicLong()
    val accepted = AtomicLong()
    val filtered = AtomicLong()
    val forwarded = AtomicLong()
    val failed = AtomicLong()
    @Volatile var probeInProgress = false
    @Volatile var result: Int = 0

    fun reset() {
        listOf(packets, accepted, filtered, forwarded, failed).forEach { it.set(0) }
        result = 0
    }

    fun probe() {
        if (probeInProgress) return
        probeInProgress = true
        result = 0
        Thread({
            try {
                val name = "probe-${java.lang.Long.toHexString(System.nanoTime())}.alraqib-test.example"
                val request = query(name)
                val direct = runCatching {
                    val destination = InetAddress.getByAddress(DnsWire.virtualDns)
                    DatagramSocket().use { socket ->
                        // No protect(): this is a normal client-side packet to the tunnel, not an upstream socket.
                        socket.connect(InetSocketAddress(destination, 53))
                        socket.soTimeout = 1500
                        socket.send(DatagramPacket(request, request.size))
                        val buffer = ByteArray(512)
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val reply = buffer.copyOf(packet.length)
                        val q = DnsWire.question(reply)
                        reply.size >= 16 && DnsWire.u16(reply, 0) == DnsWire.u16(request, 0) &&
                            DnsWire.u16(reply, 6) == 1 && q?.name == name &&
                            reply.takeLast(4) == listOf<Byte>(127, 0, 0, 1)
                    }
                }.getOrDefault(false)
                if (!direct) { result = R.string.probe_direct_failed; return@Thread }
                // getAllByName uses Android's normal resolver; a unique reserved name avoids cache hits.
                val system = runCatching { InetAddress.getAllByName(name).any { it.isLoopbackAddress } }.getOrDefault(false)
                result = if (system) R.string.probe_pass else R.string.probe_system_failed
            } finally { probeInProgress = false }
        }, "guardian-self-test").start()
    }

    private fun query(host: String): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        val id = java.security.SecureRandom().nextInt(65536)
        bytes.write(byteArrayOf((id ushr 8).toByte(), id.toByte(), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in host.split('.')) {
            bytes.write(label.length)
            bytes.write(label.toByteArray(Charsets.US_ASCII))
        }
        bytes.write(byteArrayOf(0, 0, 1, 0, 1))
        return bytes.toByteArray()
    }
}
