package org.alraqib

import org.junit.Assert.*
import org.junit.Test

class FilteringTest {
    private fun put(buffer: ByteArray, i: Int, n: Int) {
        buffer[i] = (n ushr 8).toByte(); buffer[i + 1] = n.toByte()
    }

    private fun request(host: String = "alraqib-test.example", type: Int = 1): ByteArray {
        val q = host.split('.').flatMap { label -> listOf(label.length.toByte()) + label.encodeToByteArray().toList() }
        val result = ByteArray(28 + 12 + q.size + 5)
        result[0] = 0x45; put(result, 2, result.size); result[8] = 64; result[9] = 17
        byteArrayOf(10, 172.toByte(), 96, 2).copyInto(result, 12)
        DnsWire.virtualDns.copyInto(result, 16)
        put(result, 20, 44444); put(result, 22, 53); put(result, 24, result.size - 20)
        put(result, 28, 0xc0de); put(result, 30, 0x0100); put(result, 32, 1)
        q.toByteArray().copyInto(result, 40)
        put(result, 41 + q.size, type); put(result, 43 + q.size, 1)
        return result
    }

    @Test fun hostsFormatAndIdn() {
        val input = sequenceOf("\uFEFF# sample", "0.0.0.0 Example.COM. www.example.com # comment", "127.0.0.1 café.example",
            "::1 ipv6.example", ":: zero.example", "example.net", "# ignore.example", "1.2.3.4", "http://bad.example/",
            "8.8.8.8 wrong.example", "localhost.localdomain", "invalid_domain.example", "example.net", "*.wild.example")
        assertEquals(setOf("example.com", "www.example.com", "xn--caf-dma.example", "ipv6.example", "zero.example", "example.net"), parseHosts(input))
    }

    @Test fun matchingRespectsLabels() {
        val list = setOf("example.com", "child.example.com")
        assertEquals("child.example.com", matchHost("a.child.example.com", list))
        assertEquals("example.com", matchHost("deep.example.com", list))
        assertNull(matchHost("badexample.com", list))
        assertNull(matchHost("example.com.evil.net", list))
    }

    @Test fun regularQueryAndAaaaSinkUseOriginalIdAndLoopback() {
        for ((type, address) in listOf(1 to byteArrayOf(127, 0, 0, 1), 28 to ByteArray(16).apply { this[15] = 1 })) {
            val raw = request(type = type)
            val q = requireNotNull(DnsWire.parse(raw, raw.size))
            val response = DnsWire.sink(q)
            assertEquals("alraqib-test.example", q.q.name)
            assertEquals(type, q.q.type)
            assertEquals(0xc0de, DnsWire.u16(response, 0))
            assertEquals(1, DnsWire.u16(response, 6))
            assertArrayEquals(address, response.takeLast(address.size).toByteArray())
            val packet = DnsWire.packet(q, response)
            assertEquals(44444, DnsWire.u16(packet, 22))
            assertEquals(packet.size, DnsWire.u16(packet, 2))
            assertEquals(0xffff, folded(packet, 0, 20))
            val pseudo = folded(packet, 12, 20) + 17 + packet.size - 20
            assertEquals(0xffff, folded(packet, 20, packet.size, pseudo))
        }
    }

    private fun folded(buf: ByteArray, start: Int, end: Int, seed: Int = 0): Int {
        var sum = seed
        for (i in start until end step 2) {
            sum += ((buf[i].toInt() and 255) shl 8) + if (i + 1 < end) (buf[i + 1].toInt() and 255) else 0
            sum = (sum and 65535) + (sum ushr 16)
        }
        return sum
    }

    @Test fun blockedOtherRecordAndUpstreamFailureHaveCorrectRcode() {
        val raw = request(type = 65)
        val q = requireNotNull(DnsWire.parse(raw, raw.size))
        assertEquals(3, DnsWire.u16(DnsWire.sink(q), 2) and 15)
        assertEquals(2, DnsWire.u16(DnsWire.local(q, 2), 2) and 15)
    }

    @Test fun rejectsInvalidAndTruncatedWire() {
        val raw = request()
        for (len in raw.indices) assertNull(DnsWire.parse(raw, len))
        assertNull(DnsWire.parse(raw.copyOf().also { it[6] = 0x20 }, raw.size))
        assertNull(DnsWire.parse(raw.copyOf().also { it[9] = 6 }, raw.size))
        assertNull(DnsWire.parse(raw.copyOf().also { it[19] = 99 }, raw.size))
        assertNull(DnsWire.parse(raw.copyOf().also { it[40] = 0xc0.toByte() }, raw.size))
        assertNull(DnsWire.parse(raw.copyOf().also { it[33] = 2 }, raw.size))
    }

    @Test fun mismatchedOrSpoofedUpstreamReplyRejected() {
        val raw = request()
        val q = requireNotNull(DnsWire.parse(raw, raw.size))
        val ok = DnsWire.sink(q)
        assertTrue(DnsWire.validUpstream(q, ok))
        assertFalse(DnsWire.validUpstream(q, ok.copyOf().also { it[1] = 0 }))
        assertFalse(DnsWire.validUpstream(q, ok.copyOf().also { it[13] = 'x'.code.toByte() }))
        assertFalse(DnsWire.validUpstream(q, q.dns))
    }

    @Test fun dnsParsingHandlesRandomMalformedInputs() {
        val random = kotlin.random.Random(17296)
        repeat(3000) {
            val raw = random.nextBytes(random.nextInt(0, 1510))
            DnsWire.parse(raw, raw.size)
            DnsWire.question(raw)
        }
    }

    @Test fun boundedKeywordRulesAvoidCommonSubstringFalsePositives() {
        val rules = KeywordRules.parse(sequenceOf("substring xvideos", "substring porn", "token sex", "token xxx"))
        assertTrue(rules.matches("newxvideosmirror.example"))
        assertTrue(rules.matches("example.xxx"))
        assertTrue(rules.matches("best-sex24.example"))
        assertFalse(rules.matches("sussex.example"))
        assertFalse(rules.matches("texts.example"))
        assertFalse(rules.matches("xn--porn-example.example"))
    }

    @Test fun bundledListHasExpectedCountAndReservedDomain() {
        val file = java.io.File("src/main/assets/blocklist.hosts.bin")
        java.util.zip.GZIPInputStream(file.inputStream()).bufferedReader().use { reader ->
            val hosts = parseHosts(reader.lineSequence())
            assertEquals(262009, hosts.size)
            assertTrue(hosts.contains("alraqib-test.example"))
        }
    }
}
