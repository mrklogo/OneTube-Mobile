package com.example.network

import android.content.Context
import android.net.wifi.WifiManager
import com.example.core.ContractConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

data class DiscoveredServer(
    val serverId: String,
    val name: String,
    val httpPort: Int,
    val version: String,
    val apiVersion: String,
    val pairingRequired: Boolean,
    val candidateHosts: List<String>
)

/**
 * §4 Zero-config multi-interface UDP LAN discovery (port 47821).
 * Works 100% offline over Wi-Fi, hotspot, Ethernet, USB tethering, Bluetooth PAN,
 * including RFC 1918 and link-local 169.254.0.0/16 interfaces.
 * NEVER uses NET_CAPABILITY_VALIDATED.
 */
class LanDiscoveryClient(
    private val context: Context? = null
) {

    /**
     * Runs one discovery round per §4.4:
     * Sends probes at t = 0 ms, 400 ms, 800 ms on every active non-loopback IPv4 interface
     * to both directed broadcast and 255.255.255.255, collecting announces until t = 2000 ms.
     */
    suspend fun discoverServers(
        deviceId: String,
        targetServerId: String? = null
    ): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val multicastLock = runCatching {
            val wm = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.createMulticastLock("onetube_udp_discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        try {
            val probePayload = JSONObject().apply {
                put("magic", ContractConstants.DISCOVER_MAGIC)
                put("device_id", deviceId)
            }.toString().toByteArray(Charsets.UTF_8)

            val interfaces = enumerateIpv4Interfaces()
            val globalBroadcast = InetAddress.getByName("255.255.255.255")

            val rawHits = coroutineScope {
                if (interfaces.isEmpty()) {
                    listOf(
                        async {
                            probeOnSocket(null, listOf(globalBroadcast), probePayload)
                        }
                    ).awaitAll().flatten()
                } else {
                    interfaces.map { binding ->
                        async {
                            val targets = buildList {
                                binding.directedBroadcast?.let { add(it) }
                                add(globalBroadcast)
                            }.distinctBy { it.hostAddress }
                            probeOnSocket(binding.localAddress, targets, probePayload)
                        }
                    }.awaitAll().flatten()
                }
            }

            // §4.4.4 Deduplicate by server_id, keeping source IPs in arrival order
            val orderedByServerId = LinkedHashMap<String, MutableAnnounce>()
            for (hit in rawHits.sortedBy { it.receivedAtNs }) {
                if (targetServerId != null && hit.serverId != targetServerId) continue
                val existing = orderedByServerId[hit.serverId]
                if (existing == null) {
                    orderedByServerId[hit.serverId] = MutableAnnounce(
                        serverId = hit.serverId,
                        name = hit.name,
                        httpPort = hit.httpPort,
                        version = hit.version,
                        apiVersion = hit.apiVersion,
                        pairingRequired = hit.pairingRequired,
                        hosts = linkedSetOf(hit.sourceIp)
                    )
                } else {
                    existing.hosts.add(hit.sourceIp)
                }
            }

            orderedByServerId.values.map {
                DiscoveredServer(
                    serverId = it.serverId,
                    name = it.name,
                    httpPort = it.httpPort,
                    version = it.version,
                    apiVersion = it.apiVersion,
                    pairingRequired = it.pairingRequired,
                    candidateHosts = it.hosts.toList()
                )
            }
        } finally {
            runCatching { multicastLock?.release() }
        }
    }

    private data class InterfaceBinding(
        val localAddress: Inet4Address,
        val directedBroadcast: InetAddress?
    )

    private data class RawAnnounceHit(
        val serverId: String,
        val name: String,
        val httpPort: Int,
        val version: String,
        val apiVersion: String,
        val pairingRequired: Boolean,
        val sourceIp: String,
        val receivedAtNs: Long
    )

    private data class MutableAnnounce(
        val serverId: String,
        val name: String,
        val httpPort: Int,
        val version: String,
        val apiVersion: String,
        val pairingRequired: Boolean,
        val hosts: LinkedHashSet<String>
    )

    private fun enumerateIpv4Interfaces(): List<InterfaceBinding> {
        val result = mutableListOf<InterfaceBinding>()
        val ifaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return result
        while (ifaces.hasMoreElements()) {
            val nif = ifaces.nextElement()
            val active = runCatching { nif.isUp && !nif.isLoopback }.getOrDefault(false)
            if (!active) continue
            for (ifAddr in nif.interfaceAddresses) {
                val addr = ifAddr.address as? Inet4Address ?: continue
                if (addr.isLoopbackAddress) continue
                val broadcast = ifAddr.broadcast ?: computeDirectedBroadcast(addr, ifAddr.networkPrefixLength)
                result.add(InterfaceBinding(addr, broadcast))
            }
        }
        return result
    }

    private fun computeDirectedBroadcast(addr: Inet4Address, prefixLen: Short): InetAddress? {
        if (prefixLen !in 1..32) return null
        val bytes = addr.address
        val ipInt = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        val mask = if (prefixLen.toInt() == 32) -1 else (-1 shl (32 - prefixLen.toInt()))
        val bcastInt = ipInt or mask.inv()
        val out = byteArrayOf(
            ((bcastInt ushr 24) and 0xFF).toByte(),
            ((bcastInt ushr 16) and 0xFF).toByte(),
            ((bcastInt ushr 8) and 0xFF).toByte(),
            (bcastInt and 0xFF).toByte()
        )
        return runCatching { InetAddress.getByAddress(out) }.getOrNull()
    }

    private suspend fun probeOnSocket(
        bindAddress: Inet4Address?,
        targets: List<InetAddress>,
        probePayload: ByteArray
    ): List<RawAnnounceHit> = coroutineScope {
        val socket = runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                if (bindAddress != null) {
                    bind(InetSocketAddress(bindAddress, 0))
                } else {
                    bind(InetSocketAddress(0))
                }
            }
        }.getOrNull() ?: return@coroutineScope emptyList()

        val hits = mutableListOf<RawAnnounceHit>()
        try {
            val startMs = System.currentTimeMillis()
            val deadlineMs = startMs + ContractConstants.DISCOVERY_LISTEN_WINDOW_MS

            // Send probes at t = 0 ms, 400 ms, 800 ms
            val senderJob = launch(Dispatchers.IO) {
                var prevOffset = 0L
                for (offset in ContractConstants.DISCOVERY_SEND_OFFSETS_MS) {
                    val waitMs = offset - prevOffset
                    if (waitMs > 0) delay(waitMs)
                    prevOffset = offset
                    for (target in targets) {
                        runCatching {
                            val packet = DatagramPacket(
                                probePayload,
                                probePayload.size,
                                target,
                                ContractConstants.UDP_DISCOVERY_PORT
                            )
                            socket.send(packet)
                        }
                    }
                }
            }

            val buffer = ByteArray(ContractConstants.DISCOVERY_MAX_DATAGRAM_BYTES + 64)
            while (true) {
                val remaining = (deadlineMs - System.currentTimeMillis()).toInt()
                if (remaining <= 0) break
                socket.soTimeout = remaining.coerceAtMost(250)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    if (packet.length > ContractConstants.DISCOVERY_MAX_DATAGRAM_BYTES) continue
                    val sourceIp = packet.address?.hostAddress ?: continue
                    val parsed = parseAnnounce(
                        String(packet.data, packet.offset, packet.length, Charsets.UTF_8),
                        sourceIp
                    )
                    if (parsed != null) {
                        hits.add(parsed)
                    }
                } catch (_: SocketTimeoutException) {
                    // Continue until 2000 ms window ends
                } catch (_: Exception) {
                    break
                }
            }
            senderJob.cancel()
        } finally {
            runCatching { socket.close() }
        }
        hits
    }

    private fun parseAnnounce(jsonStr: String, sourceIp: String): RawAnnounceHit? {
        return runCatching {
            val obj = JSONObject(jsonStr)
            if (obj.optString("magic") != ContractConstants.ANNOUNCE_MAGIC) return null
            val serverId = obj.optString("server_id")
            if (!ContractConstants.UUID_V4_REGEX.matches(serverId)) return null
            val name = obj.optString("name").trim()
            if (name.isEmpty()) return null
            val httpPort = obj.optInt("http_port", ContractConstants.HTTP_PORT)
            val version = obj.optString("version", "2.0.0")
            val apiVersion = obj.optString("api_version", ContractConstants.API_VERSION)
            val pairingRequired = obj.optBoolean("pairing_required", true)
            RawAnnounceHit(
                serverId = serverId,
                name = name,
                httpPort = httpPort,
                version = version,
                apiVersion = apiVersion,
                pairingRequired = pairingRequired,
                sourceIp = sourceIp,
                receivedAtNs = System.nanoTime()
            )
        }.getOrNull()
    }
}
