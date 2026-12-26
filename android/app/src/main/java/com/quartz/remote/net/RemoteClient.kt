package com.quartz.remote.net

import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class RemoteClient(private val listener: Listener) {

    interface Listener {
        fun onConnecting(host: String)
        fun onConnected(hostName: String, hostIp: String)
        fun onDisconnected(reason: String)
        fun onLatency(ms: Long)
        fun onError(message: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val udpExecutor = Executors.newSingleThreadExecutor()
    private val tcpSendExecutor = Executors.newSingleThreadExecutor()
    private val seq = AtomicInteger(0)
    private val connected = AtomicBoolean(false)

    @Volatile private var sessionToken: Int = 0
    @Volatile private var udpAddress: InetAddress? = null
    @Volatile private var udpPort: Int = Protocol.DEFAULT_UDP_PORT
    @Volatile private var udpSocket: DatagramSocket? = null
    @Volatile private var tcpSocket: Socket? = null
    @Volatile private var tcpWriter: BufferedWriter? = null
    @Volatile private var sessionThread: Thread? = null

    val isConnected: Boolean get() = connected.get()

    fun connect(hostIp: String, tcpPort: Int, pin: String) {
        disconnect(silent = true)
        mainHandler.post { listener.onConnecting(hostIp) }

        val t = Thread({
            var sock: Socket? = null
            var uSock: DatagramSocket? = null
            try {
                sock = Socket()
                sock.tcpNoDelay = true
                sock.connect(InetSocketAddress(hostIp, tcpPort), 4000)
                sock.soTimeout = 10000
                tcpSocket = sock

                val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                tcpWriter = writer

                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                writer.write(Protocol.buildHelloJson(deviceName, pin))
                writer.newLine()
                writer.flush()

                val welcomeLine = reader.readLine() ?: throw Exception("Сервер закрыл соединение")
                val welcome = JSONObject(welcomeLine)
                if (!welcome.optBoolean("ok", false)) {
                    val err = welcome.optString("error", "auth_failed")
                    val msg = if (err == "invalid_pin") "Неверный PIN-код" else "Ошибка: $err"
                    mainHandler.post { listener.onError(msg) }
                    return@Thread
                }

                sessionToken = welcome.optLong("token", 0L).toInt()
                udpPort = welcome.optInt("udpPort", Protocol.DEFAULT_UDP_PORT)
                val hostName = welcome.optString("name", hostIp)

                udpAddress = InetAddress.getByName(hostIp)
                uSock = DatagramSocket()
                udpSocket = uSock
                seq.set(0)
                connected.set(true)

                mainHandler.post { listener.onConnected(hostName, hostIp) }

                val pingThread = Thread({
                    while (connected.get() && !Thread.currentThread().isInterrupted) {
                        try {
                            Thread.sleep(3000)
                            if (!connected.get()) break
                            synchronized(writer) {
                                writer.write(Protocol.buildPingJson(System.currentTimeMillis()))
                                writer.newLine()
                                writer.flush()
                            }
                        } catch (_: Exception) {
                            break
                        }
                    }
                }, "Quartz-Ping")
                pingThread.isDaemon = true
                pingThread.start()

                while (connected.get()) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val msg = JSONObject(line)
                    if (msg.optString("type") == "pong") {
                        val ts = msg.optLong("ts", 0L)
                        if (ts > 0L) {
                            val rtt = (System.currentTimeMillis() - ts).coerceAtLeast(0L)
                            mainHandler.post { listener.onLatency(rtt) }
                        }
                    }
                }
                pingThread.interrupt()
            } catch (e: Exception) {
                if (connected.get()) {
                    mainHandler.post { listener.onError(e.message ?: "Ошибка сети") }
                } else {
                    mainHandler.post { listener.onError("Не удалось подключиться к $hostIp:$tcpPort: ${e.message ?: "таймаут"}") }
                }
            } finally {
                val wasConnected = connected.getAndSet(false)
                sessionToken = 0
                try { uSock?.close() } catch (_: Exception) {}
                try { sock?.close() } catch (_: Exception) {}
                udpSocket = null
                tcpSocket = null
                tcpWriter = null
                if (wasConnected) {
                    mainHandler.post { listener.onDisconnected("Соединение закрыто") }
                }
            }
        }, "Quartz-TCP")
        sessionThread = t
        t.start()
    }

    fun disconnect(silent: Boolean = false) {
        val was = connected.getAndSet(false)
        sessionToken = 0
        try { tcpSocket?.close() } catch (_: Exception) {}
        try { udpSocket?.close() } catch (_: Exception) {}
        tcpSocket = null
        tcpWriter = null
        udpSocket = null
        sessionThread?.interrupt()
        sessionThread = null
        if (was && !silent) {
            mainHandler.post { listener.onDisconnected("Отключено") }
        }
    }

    fun sendMouseMove(dx: Int, dy: Int) {
        if (!connected.get()) return
        val s = seq.incrementAndGet() and 0xFFFF
        val cdx = dx.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        val cdy = dy.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        sendUdp(Protocol.buildMouseMove(sessionToken, s, cdx, cdy))
    }

    fun sendMouseButton(button: Byte, action: Byte) {
        if (!connected.get()) return
        val s = seq.incrementAndGet() and 0xFFFF
        sendUdp(Protocol.buildMouseButton(sessionToken, s, button, action))
    }

    fun sendMouseScroll(dx: Int, dy: Int) {
        if (!connected.get()) return
        val s = seq.incrementAndGet() and 0xFFFF
        val cdx = dx.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        val cdy = dy.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        sendUdp(Protocol.buildMouseScroll(sessionToken, s, cdx, cdy))
    }

    fun sendKeyText(text: String) {
        if (!connected.get() || text.isEmpty()) return
        sendTcpJson(Protocol.buildKeyTextJson(text))
    }

    fun sendKeyEvent(vk: Int, action: String = "tap") {
        if (!connected.get() || vk == 0) return
        sendTcpJson(Protocol.buildKeyEventJson(vk, action))
    }

    fun sendKeyCombo(vks: List<Int>) {
        if (!connected.get() || vks.isEmpty()) return
        sendTcpJson(Protocol.buildKeyComboJson(vks))
    }

    fun sendMedia(action: String) {
        if (!connected.get() || action.isBlank()) return
        sendTcpJson(Protocol.buildMediaJson(action))
    }

    private fun sendTcpJson(json: String) {
        val writer = tcpWriter ?: return
        tcpSendExecutor.execute {
            try {
                synchronized(writer) {
                    writer.write(json)
                    writer.newLine()
                    writer.flush()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun sendUdp(data: ByteArray) {
        val sock = udpSocket ?: return
        val addr = udpAddress ?: return
        val port = udpPort
        udpExecutor.execute {
            try { sock.send(DatagramPacket(data, data.size, addr, port)) } catch (_: Exception) {}
        }
    }

    fun shutdown() {
        disconnect(silent = true)
        udpExecutor.shutdownNow()
        tcpSendExecutor.shutdownNow()
    }
}
