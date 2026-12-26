package com.quartz.remote.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.quartz.remote.net.Protocol
import com.quartz.remote.net.RemoteClient

class KeyboardTabView(
    context: Context,
    private val client: RemoteClient
) : ScrollView(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    private val activeModifiers = LinkedHashSet<Int>()
    private val modViews = LinkedHashMap<Int, TextView>()
    private lateinit var fKeysContainer: LinearLayout
    private lateinit var liveInput: LiveInputEditText

    private var lastSyncedText = ""
    private var suppressWatcher = false

    private val repeatHandler = Handler(Looper.getMainLooper())

    init {
        isFillViewport = true
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // 1. Live System Keyboard Input Bar (RU / EN / Swipe / Emoji)
        val inputCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = roundBg("#181C28", 16f)
        }

        liveInput = LiveInputEditText(context).apply {
            hint = "Печатайте здесь (RU / EN / свайп)..."
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(4), dp(6), dp(6), dp(6))
            maxLines = 2

            onEmptyBackspace = {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                sendKeyWithMods(Protocol.VK.BACK)
            }
            onEnterPressed = {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                sendKeyWithMods(Protocol.VK.RETURN)
                clearLocalBuffer()
            }

            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    sendKeyWithMods(Protocol.VK.RETURN)
                    clearLocalBuffer()
                    true
                } else false
            }

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (suppressWatcher) return
                    val current = s?.toString() ?: ""
                    syncTextDiff(current)
                }
            })
        }
        inputCard.addView(liveInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val clearBtn = createChip("✕", "#252B3D", "#94A3B8") { clearLocalBuffer() }
        inputCard.addView(clearBtn, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(6) })

        val enterBtn = createChip("↵", "#A78BFA", "#0F111A") {
            sendKeyWithMods(Protocol.VK.RETURN)
            clearLocalBuffer()
        }
        inputCard.addView(enterBtn, LinearLayout.LayoutParams(dp(44), dp(38)).apply { marginStart = dp(6) })

        root.addView(inputCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        // 2. Sticky Modifiers Row (Ctrl / Alt / Shift / Win)
        val modRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val mods = listOf(
            "Ctrl" to Protocol.VK.LCTRL,
            "Alt" to Protocol.VK.LALT,
            "Shift" to Protocol.VK.LSHIFT,
            "Win" to Protocol.VK.LWIN
        )
        mods.forEachIndexed { idx, (label, vk) ->
            val tv = createChip(label, "#181C28", "#CBD5E1") { toggleModifier(vk) }
            modViews[vk] = tv
            modRow.addView(tv, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                if (idx > 0) marginStart = dp(6)
            })
        }
        root.addView(modRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        // 3. Quick Shortcuts Strip (2 compact rows)
        val shortcuts1 = listOf(
            "Esc" to listOf(Protocol.VK.ESC),
            "Tab" to listOf(Protocol.VK.TAB),
            "Alt+Tab" to listOf(Protocol.VK.LALT, Protocol.VK.TAB),
            "Win+D" to listOf(Protocol.VK.LWIN, Protocol.VK.D),
            "Alt+F4" to listOf(Protocol.VK.LALT, Protocol.VK.F4)
        )
        root.addView(buildComboRow(shortcuts1), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6) })

        val shortcuts2 = listOf(
            "Ctrl+C" to listOf(Protocol.VK.LCTRL, Protocol.VK.C),
            "Ctrl+V" to listOf(Protocol.VK.LCTRL, Protocol.VK.V),
            "Ctrl+Z" to listOf(Protocol.VK.LCTRL, Protocol.VK.Z),
            "Ctrl+A" to listOf(Protocol.VK.LCTRL, Protocol.VK.A),
            "Ctrl+S" to listOf(Protocol.VK.LCTRL, Protocol.VK.S)
        )
        root.addView(buildComboRow(shortcuts2), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        // 4. Special + F1-F12 Toggle Row
        val specialRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        specialRow.addView(createChip("PrtScr", "#181C28", "#CBD5E1") { sendKeyWithMods(Protocol.VK.PRTSC) },
            LinearLayout.LayoutParams(0, dp(40), 1f))
        specialRow.addView(createChip("Home", "#181C28", "#CBD5E1") { sendKeyWithMods(Protocol.VK.HOME) },
            LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(6) })
        specialRow.addView(createChip("End", "#181C28", "#CBD5E1") { sendKeyWithMods(Protocol.VK.END) },
            LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(6) })
        specialRow.addView(createChip("Del", "#181C28", "#CBD5E1") { sendKeyWithMods(Protocol.VK.DELETE) },
            LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(6) })
        specialRow.addView(createChip("F1–F12", "#252B3D", "#A78BFA") {
            fKeysContainer.visibility = if (fKeysContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }, LinearLayout.LayoutParams(0, dp(40), 1.2f).apply { marginStart = dp(6) })
        root.addView(specialRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        // Expandable F1-F12 bar
        fKeysContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        val fScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(fKeysContainer)
        }
        for (i in 1..12) {
            val vk = Protocol.VK.F1 + (i - 1)
            val btn = createChip("F$i", "#181C28", "#CBD5E1") { sendKeyWithMods(vk) }
            fKeysContainer.addView(btn, LinearLayout.LayoutParams(dp(48), dp(38)).apply {
                if (i > 1) marginStart = dp(6)
            })
        }
        root.addView(fScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        // 5. Navigation Arrows + PgUp/PgDn + Space/Bksp
        val navCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = roundBg("#181C28", 16f)
        }

        val topNav = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        topNav.addView(createChip("PgUp", "#252B3D", "#94A3B8") { sendKeyWithMods(Protocol.VK.PGUP) },
            LinearLayout.LayoutParams(0, dp(48), 1f))
        topNav.addView(createRepeatableKey("↑", Protocol.VK.UP),
            LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { marginStart = dp(8) })
        topNav.addView(createChip("PgDn", "#252B3D", "#94A3B8") { sendKeyWithMods(Protocol.VK.PGDN) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
        navCard.addView(topNav, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val botNav = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        botNav.addView(createRepeatableKey("←", Protocol.VK.LEFT),
            LinearLayout.LayoutParams(0, dp(48), 1f))
        botNav.addView(createRepeatableKey("↓", Protocol.VK.DOWN),
            LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { marginStart = dp(8) })
        botNav.addView(createRepeatableKey("→", Protocol.VK.RIGHT),
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
        navCard.addView(botNav, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        val bottomActions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        bottomActions.addView(createRepeatableKey("⌫ Bksp", Protocol.VK.BACK),
            LinearLayout.LayoutParams(0, dp(48), 1.2f))
        bottomActions.addView(createChip("Пробел", "#252B3D", "#F1F5F9") { sendKeyWithMods(Protocol.VK.SPACE) },
            LinearLayout.LayoutParams(0, dp(48), 2f).apply { marginStart = dp(8) })
        bottomActions.addView(createChip("Enter ↵", "#A78BFA", "#0F111A") { sendKeyWithMods(Protocol.VK.RETURN) },
            LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { marginStart = dp(8) })
        navCard.addView(bottomActions)

        root.addView(navCard)
    }

    private fun buildComboRow(items: List<Pair<String, List<Int>>>): LinearLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        items.forEachIndexed { idx, (label, vks) ->
            val tv = createChip(label, "#181C28", "#E2E8F0") {
                if (vks.size == 1) sendKeyWithMods(vks[0])
                else {
                    clearModifiers()
                    client.sendKeyCombo(vks)
                }
            }
            row.addView(tv, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                if (idx > 0) marginStart = dp(6)
            })
        }
        return row
    }

    private fun syncTextDiff(newText: String) {
        if (newText == lastSyncedText) return

        // Common prefix diff handles Samsung Keyboard / Gboard composing & autocorrect cleanly
        val minLen = minOf(lastSyncedText.length, newText.length)
        var common = 0
        while (common < minLen && lastSyncedText[common] == newText[common]) {
            common++
        }

        val toDelete = lastSyncedText.length - common
        for (i in 0 until toDelete) {
            client.sendKeyEvent(Protocol.VK.BACK, "tap")
        }

        val added = newText.substring(common)
        if (added.isNotEmpty()) {
            // If sticky Ctrl/Alt/Win is active and user typed a single ASCII letter/digit, send as combo
            if (activeModifiers.isNotEmpty() && added.length == 1) {
                val ch = added[0].uppercaseChar()
                if (ch in 'A'..'Z' || ch in '0'..'9') {
                    val combo = activeModifiers.toMutableList()
                    combo.add(ch.code)
                    client.sendKeyCombo(combo)
                    clearModifiers()
                    clearLocalBuffer()
                    return
                }
            }
            client.sendKeyText(added)
        }

        lastSyncedText = newText
    }

    private fun clearLocalBuffer() {
        suppressWatcher = true
        lastSyncedText = ""
        liveInput.setText("")
        suppressWatcher = false
    }

    private fun toggleModifier(vk: Int) {
        if (activeModifiers.contains(vk)) activeModifiers.remove(vk)
        else activeModifiers.add(vk)
        refreshModifierUi()
    }

    private fun clearModifiers() {
        if (activeModifiers.isEmpty()) return
        activeModifiers.clear()
        refreshModifierUi()
    }

    private fun refreshModifierUi() {
        modViews.forEach { (vk, tv) ->
            if (activeModifiers.contains(vk)) {
                tv.background = roundBg("#A78BFA", 12f)
                tv.setTextColor(Color.parseColor("#0F111A"))
            } else {
                tv.background = roundBg("#181C28", 12f)
                tv.setTextColor(Color.parseColor("#CBD5E1"))
            }
        }
    }

    private fun sendKeyWithMods(vk: Int) {
        if (activeModifiers.isNotEmpty()) {
            val combo = activeModifiers.toMutableList()
            combo.add(vk)
            client.sendKeyCombo(combo)
            clearModifiers()
        } else {
            client.sendKeyEvent(vk, "tap")
        }
    }

    private fun createChip(label: String, bgHex: String, textHex: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            background = roundBg(bgHex, 12f)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }
    }

    private fun createRepeatableKey(label: String, vk: Int): TextView {
        val normalBg = roundBg("#252B3D", 12f)
        val pressedBg = roundBg("#A78BFA", 12f)
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = normalBg

            var repeatRunnable: Runnable? = null
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.background = pressedBg
                        (v as TextView).setTextColor(Color.parseColor("#0F111A"))
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        sendKeyWithMods(vk)
                        val r = object : Runnable {
                            override fun run() {
                                client.sendKeyEvent(vk, "tap")
                                repeatHandler.postDelayed(this, 90L)
                            }
                        }
                        repeatRunnable = r
                        repeatHandler.postDelayed(r, 380L)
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

    private class LiveInputEditText(context: Context) : EditText(context) {
        var onEmptyBackspace: (() -> Unit)? = null
        var onEnterPressed: (() -> Unit)? = null

        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
            val base = super.onCreateInputConnection(outAttrs) ?: return null
            return object : InputConnectionWrapper(base, true) {
                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                    if (beforeLength > 0 && text.isNullOrEmpty()) {
                        onEmptyBackspace?.invoke()
                        return true
                    }
                    return super.deleteSurroundingText(beforeLength, afterLength)
                }

                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        if (event.keyCode == KeyEvent.KEYCODE_DEL && text.isNullOrEmpty()) {
                            onEmptyBackspace?.invoke()
                            return true
                        }
                        if (event.keyCode == KeyEvent.KEYCODE_ENTER) {
                            onEnterPressed?.invoke()
                            return true
                        }
                    }
                    return super.sendKeyEvent(event)
                }
            }
        }
    }
}
