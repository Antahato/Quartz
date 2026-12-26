package com.quartz.remote.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.quartz.remote.net.Protocol
import com.quartz.remote.net.RemoteClient

class MediaTabView(
    context: Context,
    private val client: RemoteClient
) : ScrollView(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()
    private val repeatHandler = Handler(Looper.getMainLooper())

    init {
        isFillViewport = true
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(12))
        }
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // 1. Playback Card
        val playCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(18))
            background = roundBg("#181C28", 18f)
        }
        playCard.addView(createSectionLabel("ВОСПРОИЗВЕДЕНИЕ"))

        val mainTransport = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(12))
        }
        mainTransport.addView(createMediaBtn("⏮", 22f, "#252B3D", "#F1F5F9") {
            client.sendMedia("prev")
        }, LinearLayout.LayoutParams(0, dp(64), 1f))

        mainTransport.addView(createMediaBtn("⏯", 28f, "#A78BFA", "#0F111A") {
            client.sendMedia("play_pause")
        }, LinearLayout.LayoutParams(0, dp(76), 1.4f).apply {
            marginStart = dp(10)
            marginEnd = dp(10)
        })

        mainTransport.addView(createMediaBtn("⏭", 22f, "#252B3D", "#F1F5F9") {
            client.sendMedia("next")
        }, LinearLayout.LayoutParams(0, dp(64), 1f))
        playCard.addView(mainTransport)

        val seekRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        seekRow.addView(createMediaBtn("⏪ -5с", 13.5f, "#202536", "#CBD5E1") {
            client.sendMedia("seek_back")
        }, LinearLayout.LayoutParams(0, dp(46), 1f))
        seekRow.addView(createMediaBtn("⏹ Стоп", 13.5f, "#202536", "#CBD5E1") {
            client.sendMedia("stop")
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
        })
        seekRow.addView(createMediaBtn("+5с ⏩", 13.5f, "#202536", "#CBD5E1") {
            client.sendMedia("seek_fwd")
        }, LinearLayout.LayoutParams(0, dp(46), 1f))
        playCard.addView(seekRow)

        root.addView(playCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })

        // 2. Volume Card
        val volCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundBg("#181C28", 18f)
        }
        volCard.addView(createSectionLabel("ГРОМКОСТЬ (УДЕРЖАНИЕ ДЛЯ ПЛАВНОСТИ)"))

        val volRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        volRow.addView(createRepeatableMediaBtn("🔉  −", "vol_down"),
            LinearLayout.LayoutParams(0, dp(62), 1.3f))
        volRow.addView(createMediaBtn("🔇", 22f, "#252B3D", "#F1F5F9") {
            client.sendMedia("mute")
        }, LinearLayout.LayoutParams(0, dp(62), 1f).apply {
            marginStart = dp(10)
            marginEnd = dp(10)
        })
        volRow.addView(createRepeatableMediaBtn("🔊  +", "vol_up"),
            LinearLayout.LayoutParams(0, dp(62), 1.3f))
        volCard.addView(volRow)

        root.addView(volCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })

        // 3. Player & System Card
        val extraCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundBg("#181C28", 18f)
        }
        extraCard.addView(createSectionLabel("ПЛЕЕР И СИСТЕМА"))

        val quickRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(10))
        }
        quickRow.addView(createMediaBtn("Пробел", 13f, "#252B3D", "#E2E8F0") {
            client.sendMedia("space")
        }, LinearLayout.LayoutParams(0, dp(46), 1f))
        quickRow.addView(createMediaBtn("Экран (F)", 13f, "#252B3D", "#E2E8F0") {
            client.sendMedia("fullscreen")
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(8) })
        quickRow.addView(createMediaBtn("F11", 13f, "#252B3D", "#E2E8F0") {
            client.sendMedia("f11")
        }, LinearLayout.LayoutParams(0, dp(46), 0.8f).apply { marginStart = dp(8) })
        quickRow.addView(createMediaBtn("Ctrl+W", 13f, "#252B3D", "#E2E8F0") {
            client.sendKeyCombo(listOf(Protocol.VK.LCTRL, Protocol.VK.W))
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(8) })
        extraCard.addView(quickRow)

        val lockBtn = createMediaBtn("🔒 Заблокировать ПК", 14f, "#2A1F2D", "#FCA5A5") {
            AlertDialog.Builder(context)
                .setTitle("Заблокировать компьютер?")
                .setMessage("Windows перейдёт на экран блокировки.")
                .setPositiveButton("Заблокировать") { _, _ -> client.sendMedia("lock_pc") }
                .setNegativeButton("Отмена", null)
                .show()
        }
        extraCard.addView(lockBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(48)
        ))

        root.addView(extraCard)
    }

    private fun createSectionLabel(text: String): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(Color.parseColor("#A78BFA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }
    }

    private fun createMediaBtn(
        label: String,
        textSp: Float,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            background = roundBg(bgHex, 14f)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }
    }

    private fun createRepeatableMediaBtn(label: String, action: String): TextView {
        val normalBg = roundBg("#252B3D", 14f)
        val pressedBg = roundBg("#60A5FA", 14f)
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            background = normalBg

            var repeatRunnable: Runnable? = null
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.background = pressedBg
                        (v as TextView).setTextColor(Color.parseColor("#0F111A"))
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        client.sendMedia(action)
                        val r = object : Runnable {
                            override fun run() {
                                client.sendMedia(action)
                                repeatHandler.postDelayed(this, 130L)
                            }
                        }
                        repeatRunnable = r
                        repeatHandler.postDelayed(r, 320L)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = normalBg
                        (v as TextView).setTextColor(Color.parseColor("#F1F5F9"))
                        repeatRunnable?.let { repeatHandler.removeCallbacks(it) }
                        repeatRunnable = null
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun roundBg(hex: String, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(hex))
            cornerRadius = radiusDp * density
        }
    }
}
