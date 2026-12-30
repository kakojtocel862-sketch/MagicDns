package com.example.dns

import java.io.ByteArrayOutputStream
import kotlin.random.Random

/**
 * Pure Kotlin IPv4/UDP DNS packet codec for parsing TUN frames,
 * building valid response frames, and generating RFC 1035 probe queries.
 */
object DnsPacketCodec {

    private const val IPV4_HEADER_MIN = 20
    private const val UDP_HEADER_SIZE = 8
    private const val PROTOCOL_UDP = 17
    private const val DNS_PORT = 53

    data class ParsedDnsQuery(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val dnsPayload: ByteArray,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ParsedDnsQuery) return false
            return srcPort == other.srcPort &&
                dstPort == other.dstPort &&
                srcIp.contentEquals(other.srcIp) &&
                dstIp.contentEquals(other.dstIp) &&
                dnsPayload.contentEquals(other.dnsPayload)
        }

        override fun hashCode(): Int {
            var result = srcIp.contentHashCode()
            result = 31 * result + dstIp.contentHashCode()
            result = 31 * result + srcPort
            result = 31 * result + dstPort
            result = 31 * result + dnsPayload.contentHashCode()
            return result
        }
    }

    fun parseIpv4UdpDnsQuery(packet: ByteArray, length: Int): ParsedDnsQuery? {
        if (length < IPV4_HEADER_MIN + UDP_HEADER_SIZE + 12) return null

        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null

        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < IPV4_HEADER_MIN || length < ihl + UDP_HEADER_SIZE + 12) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != PROTOCOL_UDP) return null

        val totalLength = readUInt16(packet, 2).coerceAtMost(length)
        if (totalLength < ihl + UDP_HEADER_SIZE + 12) return null

        val srcPort = readUInt16(packet, ihl)
        val dstPort = readUInt16(packet, ihl + 2)
        if (dstPort != DNS_PORT) return null

        val udpLength = readUInt16(packet, ihl + 4)
        val payloadLength = (udpLength - UDP_HEADER_SIZE).coerceAtMost(totalLength - ihl - UDP_HEADER_SIZE)
        if (payloadLength < 12) return null

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        val payloadStart = ihl + UDP_HEADER_SIZE
        val dnsPayload = packet.copyOfRange(payloadStart, payloadStart + payloadLength)

        return ParsedDnsQuery(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            dnsPayload = dnsPayload,
        )
    }

    fun buildIpv4UdpDnsResponse(query: ParsedDnsQuery, dnsResponse: ByteArray): ByteArray {
        val udpLength = UDP_HEADER_SIZE + dnsResponse.size
        val totalLength = IPV4_HEADER_MIN + udpLength
        val out = ByteArray(totalLength)

        // IPv4 Header
        out[0] = 0x45.toByte() // Version 4, IHL 5 (20 bytes)
        out[1] = 0x00 // TOS
        writeUInt16(out, 2, totalLength)
        writeUInt16(out, 4, 0) // Identification
        writeUInt16(out, 6, 0x4000) // Don't Fragment
        out[8] = 64 // TTL
        out[9] = PROTOCOL_UDP.toByte()
        // Header checksum at 10..11 filled below
        System.arraycopy(query.dstIp, 0, out, 12, 4) // Swap: src becomes original dst
        System.arraycopy(query.srcIp, 0, out, 16, 4) // Swap: dst becomes original src
        writeUInt16(out, 10, ipv4HeaderChecksum(out, IPV4_HEADER_MIN))

        // UDP Header
        writeUInt16(out, 20, query.dstPort) // 53
        writeUInt16(out, 22, query.srcPort)
        writeUInt16(out, 24, udpLength)
        writeUInt16(out, 26, 0) // Checksum 0 is valid for UDP over IPv4 (RFC 768)

        // DNS Payload
        System.arraycopy(dnsResponse, 0, out, 28, dnsResponse.size)
        return out
    }

    /**
     * Builds a SERVFAIL DNS response matching the query's transaction ID and question section
     * so clients fail quickly instead of hanging when upstream servers fail.
     */
    fun buildServFailResponse(queryPayload: ByteArray): ByteArray? {
        if (queryPayload.size < 12) return null
        val response = queryPayload.copyOf()
        // Set QR = 1 (response), preserve Opcode & RD
        val b2 = (response[2].toInt() and 0x79) or 0x80
        response[2] = b2.toByte()
        // Set RA = 1, RCODE = 2 (SERVFAIL)
        response[3] = 0x82.toByte()
        // Zero ANCOUNT, NSCOUNT, ARCOUNT
        response[6] = 0; response[7] = 0
        response[8] = 0; response[9] = 0
        response[10] = 0; response[11] = 0
        return response
    }

    /**
     * Builds a valid RFC 1035 DNS A-record query packet for health & latency probing.
     */
    fun buildProbeQuery(domain: String = "example.com"): ByteArray {
        val stream = ByteArrayOutputStream(64)
        val txId = Random.nextInt(1, 0xFFFF)
        // Header (12 bytes)
        stream.write((txId ushr 8) and 0xFF)
        stream.write(txId and 0xFF)
        stream.write(0x01) // Flags: RD = 1
        stream.write(0x00)
        stream.write(0x00); stream.write(0x01) // QDCOUNT = 1
        stream.write(0x00); stream.write(0x00) // ANCOUNT = 0
        stream.write(0x00); stream.write(0x00) // NSCOUNT = 0
        stream.write(0x00); stream.write(0x00) // ARCOUNT = 0

        // QNAME
        domain.split('.').forEach { label ->
            if (label.isNotEmpty()) {
                val bytes = label.toByteArray(Charsets.US_ASCII)
                stream.write(bytes.size)
                stream.write(bytes)
            }
        }
        stream.write(0x00) // Root label terminator

        // QTYPE = A (1), QCLASS = IN (1)
        stream.write(0x00); stream.write(0x01)
        stream.write(0x00); stream.write(0x01)
        return stream.toByteArray()
    }

    private fun readUInt16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun writeUInt16(data: ByteArray, offset: Int, value: Int) {
        data[offset] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 1] = (value and 0xFF).toByte()
    }

    private fun ipv4HeaderChecksum(header: ByteArray, length: Int): Int {
        var sum = 0
        var i = 0
        while (i < length) {
            if (i != 10) {
                sum += readUInt16(header, i)
            }
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }
}
