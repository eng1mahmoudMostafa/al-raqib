package org.alraqib

internal object DnsWire {
    val virtualDns = byteArrayOf(10, 172.toByte(), 96, 53)
    private val tunnelIp = byteArrayOf(10, 172.toByte(), 96, 2)
    private const val PORT = 53
    private const val DNS_HEADER = 12
    private const val MTU = 1500
    const val MAX_DNS = MTU - 28

    data class Question(val name: String, val end: Int, val type: Int, val klass: Int)
    data class Request(val sourcePort: Int, val dns: ByteArray, val q: Question)

    private fun u8(bytes: ByteArray, i: Int) = bytes[i].toInt() and 0xff
    internal fun u16(bytes: ByteArray, i: Int) = (u8(bytes, i) shl 8) or u8(bytes, i + 1)
    private fun put(bytes: ByteArray, i: Int, n: Int) {
        bytes[i] = (n ushr 8).toByte()
        bytes[i + 1] = n.toByte()
    }

    // Accept only a bounded, uncompressed standard single-question UDP DNS message.
    fun question(dns: ByteArray): Question? {
        if (dns.size < DNS_HEADER + 5 || u16(dns, 4) != 1) return null
        var cursor = DNS_HEADER
        val labels = mutableListOf<String>()
        while (cursor < dns.size && cursor < DNS_HEADER + 255) {
            val length = u8(dns, cursor++)
            if (length == 0) {
                if (cursor + 4 > dns.size) return null
                return Question(labels.joinToString("."), cursor + 4, u16(dns, cursor), u16(dns, cursor + 2))
            }
            if (length > 63 || cursor + length > dns.size) return null
            val value = dns.copyOfRange(cursor, cursor + length)
            if (value.any { byte -> byte.toInt() !in 33..126 || byte.toInt() == 46 }) return null
            labels.add(value.toString(Charsets.US_ASCII))
            cursor += length
        }
        return null
    }

    fun parse(packet: ByteArray, size: Int): Request? {
        if (size !in 45..MTU || size > packet.size || u8(packet, 0) ushr 4 != 4) return null
        val ihl = (u8(packet, 0) and 15) * 4
        val total = u16(packet, 2)
        if (ihl < 20 || total != size || total < ihl + 8 + DNS_HEADER + 5 ||
            (u16(packet, 6) and 0x3fff) != 0 || u8(packet, 9) != 17 ||
            !packet.copyOfRange(12, 16).contentEquals(tunnelIp) ||
            !packet.copyOfRange(16, 20).contentEquals(virtualDns) || u16(packet, ihl + 2) != PORT ||
            u16(packet, ihl + 4) != total - ihl || u16(packet, ihl) == 0) return null
        val dns = packet.copyOfRange(ihl + 8, total)
        if (u16(dns, 2) and 0xf800 != 0 || u16(dns, 6) != 0 || u16(dns, 8) != 0) return null
        return Request(u16(packet, ihl), dns, question(dns) ?: return null)
    }

    fun validUpstream(request: Request, response: ByteArray): Boolean {
        val q = question(response) ?: return false
        return u16(response, 0) == u16(request.dns, 0) && u16(response, 2) and 0xf800 == 0x8000 &&
            q.type == request.q.type && q.klass == request.q.klass && q.name.equals(request.q.name, ignoreCase = true)
    }

    fun sink(request: Request): ByteArray {
        val address = when (request.q.type) {
            1 -> byteArrayOf(127, 0, 0, 1)
            28 -> ByteArray(16).also { it[15] = 1 }
            else -> null
        }
        if (address == null || request.q.klass != 1) return local(request, 3)
        return local(request, 0, address)
    }

    fun local(request: Request, rcode: Int, address: ByteArray? = null): ByteArray {
        val end = request.q.end
        val dns = request.dns.copyOf(end + if (address == null) 0 else 12 + address.size)
        put(dns, 2, 0x8080 or (u16(request.dns, 2) and 0x0110) or rcode)
        put(dns, 6, if (address == null) 0 else 1)
        put(dns, 8, 0)
        put(dns, 10, 0)
        if (address != null) {
            put(dns, end, 0xc00c)
            put(dns, end + 2, request.q.type)
            put(dns, end + 4, 1)
            // Zero TTL so a local policy update isn't held behind a filter-specific answer.
            put(dns, end + 10, address.size)
            address.copyInto(dns, end + 12)
        }
        return dns
    }

    fun packet(request: Request, dns: ByteArray): ByteArray {
        require(dns.size <= MAX_DNS)
        val packet = ByteArray(28 + dns.size)
        packet[0] = 0x45
        put(packet, 2, packet.size)
        packet[8] = 64
        packet[9] = 17
        virtualDns.copyInto(packet, 12)
        tunnelIp.copyInto(packet, 16)
        put(packet, 10, checksum(packet, 0, 20))
        put(packet, 20, PORT)
        put(packet, 22, request.sourcePort)
        put(packet, 24, 8 + dns.size)
        dns.copyInto(packet, 28)
        val udp = checksum(packet, 20, packet.size,
            u16(packet, 12) + u16(packet, 14) + u16(packet, 16) + u16(packet, 18) + 17 + 8 + dns.size)
        put(packet, 26, if (udp == 0) 0xffff else udp)
        return packet
    }

    private fun checksum(bytes: ByteArray, start: Int, end: Int, seed: Int = 0): Int {
        var sum = seed
        for (i in start until end step 2) sum += (u8(bytes, i) shl 8) or (if (i + 1 < end) u8(bytes, i + 1) else 0)
        while (sum ushr 16 != 0) sum = (sum and 0xffff) + (sum ushr 16)
        return sum.inv() and 0xffff
    }
}
