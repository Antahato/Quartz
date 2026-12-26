package com.quartz.remote.net

import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

data class DiscoveredHost(
    val name: String,
    val ip: String,
    val tcpPort: Int,
    val udpPort: Int,
    val pinRequired: Boolean,
    val vigem: Boolean
)

object DiscoveryClient {

    fun scan(context: Context? = null, timeoutMs: Int = 1600): List<DiscoveredHost> {
        val found = LinkedHashMap<String, DiscoveredHost>()
        var socket: DatagramSocket? = null
        var multicastLock: WifiManager.MulticastLock? = null

        try {
            if (context != null) {
                try {
                    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    multicastLock = wm?.createMulticastLock("quartz_discovery")?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } catch (_: Exception) {
                }
            }

            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 250
            }

            val payload = Protocol.DISCOVER_MAGIC.toByteArray(Charsets.UTF_8)
            val targets = collectBroadcastAddresses()

            fun sendProbes() {
                for (addr in targets) {
                    try {
                        socket.send(DatagramPacket(payload, payload.size, addr, Protocol.DISCOVERY_PORT))
                    } catch (_: Exception) {
                    }
                }
            }

            val start = System.currentTimeMillis()
            val deadline = start + timeoutMs
            var secondProbeSent = false
            val recvBuf = ByteArray(1024)

            sendProbes()

            while (System.currentTimeMillis() < deadline) {
                if (!secondProbeSent && System.currentTimeMillis() - start >= 350L) {
                    secondProbeSent = true
                    sendProbes()
                }
                try {
                    val respPkt = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(respPkt)
                    val text = String(respPkt.data, 0, respPkt.length, Charsets.UTF_8)
                    val json = JSONObject(text)
                    if (json.optString("magic") == Protocol.HOST_MAGIC) {
                        val ip = respPkt.address.hostAddress ?: continue
                        found[ip] = DiscoveredHost(
                            name = json.optString("name", ip),
                            ip = ip,
                            tcpPort = json.optInt("tcpPort", Protocol.DEFAULT_TCP_PORT),
                            udpPort = json.optInt("udpPort", Protocol.DEFAULT_UDP_PORT),
                            pinRequired = json.optBoolean("pinRequired", true),
                            vigem = json.optBoolean("vigem", false)
                        )
                    }
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        } finally {
            try { socket?.close() } catch (_: Exception) {}
            try {
                if (multicastLock?.isHeld == true) multicastLock.release()
            } catch (_: Exception) {}
        }
        return found.values.toList()
    }

    private fun collectBroadcastAddresses(): Set<InetAddress> {
        val result = LinkedHashSet<InetAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    ia.broadcast?.let { result.add(it) }
                }
            }
        } catch (_: Exception) {}
        try { result.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) {}
        return result
    }
}
