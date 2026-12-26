package com.quartz.remote.net

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Protocol {
    const val DISCOVERY_PORT = 45678
    const val DEFAULT_TCP_PORT = 45679
    const val DEFAULT_UDP_PORT = 45680
    const val DISCOVER_MAGIC = "QUARTZ_DISCOVER_V1"
    const val HOST_MAGIC = "QUARTZ_HOST_V1"

    const val TYPE_MOUSE_MOVE: Byte = 0x01
    const val TYPE_MOUSE_BUTTON: Byte = 0x02
    const val TYPE_MOUSE_SCROLL: Byte = 0x03
    const val TYPE_GAMEPAD_STATE: Byte = 0x04

    const val BTN_LEFT: Byte = 0
    const val BTN_RIGHT: Byte = 1
    const val BTN_MIDDLE: Byte = 2

    const val ACT_UP: Byte = 0
    const val ACT_DOWN: Byte = 1
    const val ACT_CLICK: Byte = 2

    fun buildHelloJson(deviceName: String, pin: String): String {
        return JSONObject()
            .put("type", "hello")
            .put("device", deviceName)
            .put("pin", pin)
            .put("proto", 1)
            .toString()
    }

    fun buildPingJson(ts: Long): String {
        return JSONObject()
            .put("type", "ping")
            .put("ts", ts)
            .toString()
    }

    fun buildKeyTextJson(text: String): String {
        return JSONObject()
            .put("type", "key_text")
            .put("text", text)
            .toString()
    }

    fun buildKeyEventJson(vk: Int, action: String = "tap"): String {
        return JSONObject()
            .put("type", "key_event")
            .put("vk", vk)
            .put("action", action)
            .toString()
    }

    fun buildKeyComboJson(vks: List<Int>): String {
        val arr = JSONArray()
        for (vk in vks) arr.put(vk)
        return JSONObject()
            .put("type", "key_combo")
            .put("vks", arr)
            .toString()
    }

    fun buildMediaJson(action: String): String {
        return JSONObject()
            .put("type", "media")
            .put("action", action)
            .toString()
    }

    object VK {
        const val BACK = 0x08
        const val TAB = 0x09
        const val RETURN = 0x0D
        const val ESC = 0x1B
        const val SPACE = 0x20
        const val PGUP = 0x21
        const val PGDN = 0x22
        const val END = 0x23
        const val HOME = 0x24
        const val LEFT = 0x25
        const val UP = 0x26
        const val RIGHT = 0x27
        const val DOWN = 0x28
        const val PRTSC = 0x2C
        const val INSERT = 0x2D
        const val DELETE = 0x2E
        const val LWIN = 0x5B
        const val LSHIFT = 0xA0
        const val LCTRL = 0xA2
        const val LALT = 0xA4
        const val F1 = 0x70
        const val F4 = 0x73
        const val F11 = 0x7A
        const val A = 0x41
        const val C = 0x43
        const val D = 0x44
        const val S = 0x53
        const val V = 0x56
        const val W = 0x57
        const val X = 0x58
        const val Z = 0x5A
    }

    fun buildMouseMove(token: Int, seq: Int, dx: Short, dy: Short): ByteArray {
        val buf = ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(token)
        buf.put(TYPE_MOUSE_MOVE)
        buf.putShort(seq.toShort())
        buf.putShort(dx)
        buf.putShort(dy)
        return buf.array()
    }

    fun buildMouseButton(token: Int, seq: Int, button: Byte, action: Byte): ByteArray {
        val buf = ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(token)
        buf.put(TYPE_MOUSE_BUTTON)
        buf.putShort(seq.toShort())
        buf.put(button)
        buf.put(action)
        return buf.array()
    }

    fun buildMouseScroll(token: Int, seq: Int, dx: Short, dy: Short): ByteArray {
        val buf = ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(token)
        buf.put(TYPE_MOUSE_SCROLL)
        buf.putShort(seq.toShort())
        buf.putShort(dx)
        buf.putShort(dy)
        return buf.array()
    }

    fun buildGamepadState(
        token: Int,
        seq: Int,
        buttons: Int,
        lx: Short,
        ly: Short,
        rx: Short,
        ry: Short,
        lt: Int,
        rt: Int,
        flags: Int = 0
    ): ByteArray {
        val buf = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(token)
        buf.put(TYPE_GAMEPAD_STATE)
        buf.putShort(seq.toShort())
        buf.putShort(buttons.toShort())
        buf.putShort(lx)
        buf.putShort(ly)
        buf.putShort(rx)
        buf.putShort(ry)
        buf.put(lt.toByte())
        buf.put(rt.toByte())
        buf.put(flags.toByte())
        buf.putShort(0)
        return buf.array()
    }
}
