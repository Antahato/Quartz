package com.quartz.remote.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.quartz.remote.net.DiscoveredHost
import com.quartz.remote.net.DiscoveryClient
import com.quartz.remote.net.Protocol

object ConnectDialog {

    fun show(
        context: Context,
        savedIp: String,
        savedPort: Int,
        savedPin: String,
        onConnect: (ip: String, port: Int, pin: String) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(12))
            setBackgroundColor(Color.parseColor("#181C28"))
        }

        val title = TextView(context).apply {
            text = "Подключение к Quartz PC"
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(0, 0, 0, dp(10))
        }
        root.addView(title)

        val scanStatus = TextView(context).apply {
            text = "Поиск ПК в Wi-Fi сети..."
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(scanStatus)

        val discoveredContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(discoveredContainer)

        val ipEdit = createInput(context, "IP компьютера (например 192.168.1.10)", savedIp, InputType.TYPE_CLASS_TEXT)
        val portEdit = createInput(context, "Порт (по умолчанию 45679)", savedPort.toString(), InputType.TYPE_CLASS_NUMBER)
        val pinEdit = createInput(context, "PIN-код (4 цифры)", savedPin, InputType.TYPE_CLASS_NUMBER)

        root.addView(createLabel(context, "IP-адрес"))
        root.addView(ipEdit)
        root.addView(createLabel(context, "TCP Порт"))
        root.addView(portEdit)
        root.addView(createLabel(context, "PIN-код"))
        root.addView(pinEdit)

        val dialog = AlertDialog.Builder(context)
            .setView(root)
            .setPositiveButton("Подключиться") { _, _ ->
                val ip = ipEdit.text.toString().trim()
                val port = portEdit.text.toString().trim().toIntOrNull() ?: Protocol.DEFAULT_TCP_PORT
                val pin = pinEdit.text.toString().trim()
                if (ip.isNotEmpty()) onConnect(ip, port, pin)
            }
            .setNeutralButton("Обновить", null)
            .setNegativeButton("Отмена", null)
            .create()

        val mainHandler = Handler(Looper.getMainLooper())

        fun runScan() {
            scanStatus.text = "Поиск ПК в Wi-Fi сети..."
            discoveredContainer.removeAllViews()
            Thread {
                val hosts: List<DiscoveredHost> = DiscoveryClient.scan(context.applicationContext, 1600)
                mainHandler.post {
                    if (!dialog.isShowing) return@post
                    discoveredContainer.removeAllViews()
                    if (hosts.isEmpty()) {
                        scanStatus.text = "ПК не найден автоматически — введите IP вручную"
                    } else {
                        scanStatus.text = "Найденные ПК (нажмите для выбора):"
                        for (h in hosts) {
                            val btn = Button(context).apply {
                                text = "${h.name}  •  ${h.ip}"
                                isAllCaps = false
                                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                                setTextColor(Color.parseColor("#F1F5F9"))
                                setPadding(dp(12), dp(8), dp(12), dp(8))
                                background = GradientDrawable().apply {
                                    setColor(Color.parseColor("#252B3D"))
                                    cornerRadius = dp(10).toFloat()
                                }
                                setOnClickListener {
                                    ipEdit.setText(h.ip)
                                    portEdit.setText(h.tcpPort.toString())
                                    if (!h.pinRequired) {
                                        dialog.dismiss()
                                        onConnect(h.ip, h.tcpPort, pinEdit.text.toString().trim())
                                    }
                                }
                            }
                            val lp = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(6) }
                            discoveredContainer.addView(btn, lp)
                        }
                    }
                }
            }.start()
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { runScan() }
            runScan()
        }

        dialog.show()
    }

    private fun createLabel(context: Context, text: String): TextView {
        val density = context.resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, (8 * density).toInt(), 0, (4 * density).toInt())
        }
    }

    private fun createInput(context: Context, hint: String, value: String, inputType: Int): EditText {
        val density = context.resources.displayMetrics.density
        return EditText(context).apply {
            this.hint = hint
            setText(value)
            this.inputType = inputType
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#64748B"))
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F111A"))
                cornerRadius = 10f * density
                setStroke((1 * density).toInt(), Color.parseColor("#334155"))
            }
        }
    }
}
