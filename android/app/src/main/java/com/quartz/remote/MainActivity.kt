package com.quartz.remote

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.quartz.remote.net.Protocol
import com.quartz.remote.net.RemoteClient
import com.quartz.remote.ui.ConnectDialog
import com.quartz.remote.ui.KeyboardTabView
import com.quartz.remote.ui.MediaTabView
import com.quartz.remote.ui.TouchpadView
import com.quartz.remote.ui.UpdateDialog
import com.quartz.remote.update.GitHubUpdateService
import com.quartz.remote.update.UpdateInfo

class MainActivity : AppCompatActivity(), RemoteClient.Listener {

    private lateinit var client: RemoteClient
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var latencyText: TextView
    private lateinit var updateBtn: TextView
    private lateinit var sensitivityBar: LinearLayout
    private lateinit var touchpadView: TouchpadView
    private lateinit var contentFrame: FrameLayout

    private val tabButtons = mutableListOf<TextView>()
    private val tabViews = mutableListOf<View>()
    private var activeTab = 0
    private var availableUpdate: UpdateInfo? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("quartz_prefs", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = RemoteClient(this)
        val rootView = buildRootUi()
        setContentView(rootView)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            windowInsets
        }

        ensureLocalNetworkPermission()
        runSilentUpdateCheckIfEnabled()
    }

    private fun ensureLocalNetworkPermission() {
        if (Build.VERSION.SDK_INT >= 36) {
            val perm = "android.permission.ACCESS_LOCAL_NETWORK"
            if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(perm), 1001)
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildRootUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F111A"))
        }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(8))
        }

        val connectPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(12), dp(8))
            background = roundBg("#181C28", 20f)
            setOnClickListener { openConnectDialog() }
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_quartz_logo)
        }
        connectPill.addView(logo, LinearLayout.LayoutParams(dp(20), dp(20)).apply {
            marginEnd = dp(8)
        })

        statusDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#EF4444"))
            }
        }
        connectPill.addView(statusDot, LinearLayout.LayoutParams(dp(9), dp(9)).apply {
            marginEnd = dp(8)
        })

        statusText = TextView(this).apply {
            text = "Quartz • Подключиться"
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        }
        connectPill.addView(statusText)

        latencyText = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(8), 0, 0, 0)
        }
        connectPill.addView(latencyText)

        topBar.addView(connectPill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        updateBtn = TextView(this).apply {
            text = "↓"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = roundBg("#181C28", 18f)
            setOnClickListener { openUpdateDialog() }
        }
        topBar.addView(updateBtn, LinearLayout.LayoutParams(dp(38), dp(36)).apply {
            marginStart = dp(6)
        })

        val sensToggle = TextView(this).apply {
            text = "⚙"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = roundBg("#181C28", 18f)
            setOnClickListener {
                sensitivityBar.visibility =
                    if (sensitivityBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        topBar.addView(sensToggle, LinearLayout.LayoutParams(dp(38), dp(36)).apply {
            marginStart = dp(6)
        })

        root.addView(topBar)

        // Collapsible sensitivity bar
        val savedSens = prefs.getFloat("sensitivity", 1.4f)
        sensitivityBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(8))
            visibility = View.GONE
        }
        val sensLabel = TextView(this).apply {
            text = "Чувств.: ${String.format("%.1f", savedSens)}x"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        }
        val seek = SeekBar(this).apply {
            max = 25
            progress = ((savedSens - 0.5f) * 10f).toInt().coerceIn(0, 25)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = 0.5f + p * 0.1f
                    touchpadView.sensitivity = v
                    sensLabel.text = "Чувств.: ${String.format("%.1f", v)}x"
                    prefs.edit().putFloat("sensitivity", v).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        sensitivityBar.addView(sensLabel)
        sensitivityBar.addView(seek, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(10)
        })
        root.addView(sensitivityBar)

        // Main Content Frame
        contentFrame = FrameLayout(this).apply {
            setPadding(dp(12), dp(4), dp(12), dp(8))
        }
        root.addView(contentFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val cursorTab = buildCursorTab(savedSens)
        val keyboardTab = KeyboardTabView(this, client)
        val mediaTab = MediaTabView(this, client)
        val gamepadTab = buildPlaceholderTab("Игровой контроллер", "Этап 3: виртуальный Xbox 360 (ViGEmBus) + запасной режим клавиатуры/мыши в альбомной ориентации.")

        tabViews.addAll(listOf(cursorTab, keyboardTab, mediaTab, gamepadTab))
        tabViews.forEachIndexed { idx, v ->
            v.visibility = if (idx == 0) View.VISIBLE else View.GONE
            contentFrame.addView(v, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }

        // Bottom 4-Tab Bar
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#131622"))
            setPadding(dp(8), dp(8), dp(8), dp(10))
        }
        val labels = listOf("Курсор", "Клавиши", "Медиа", "Геймпад")
        labels.forEachIndexed { index, label ->
            val btn = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(dp(4), dp(10), dp(4), dp(10))
                setOnClickListener { selectTab(index) }
            }
            tabButtons.add(btn)
            bottomBar.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
        }
        root.addView(bottomBar)

        selectTab(0)
        return root
    }

    private fun buildCursorTab(savedSens: Float): View {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        touchpadView = TouchpadView(this).apply {
            sensitivity = savedSens
            callbacks = object : TouchpadView.Callbacks {
                override fun onMove(dx: Int, dy: Int) = client.sendMouseMove(dx, dy)
                override fun onButton(button: Byte, action: Byte) = client.sendMouseButton(button, action)
                override fun onScroll(dx: Int, dy: Int) = client.sendMouseScroll(dx, dy)
            }
        }
        layout.addView(touchpadView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        btnRow.addView(createMouseButton("ЛКМ", Protocol.BTN_LEFT), LinearLayout.LayoutParams(0, dp(56), 2f).apply {
            marginEnd = dp(8)
        })
        btnRow.addView(createMouseButton("СКМ", Protocol.BTN_MIDDLE), LinearLayout.LayoutParams(0, dp(56), 1f).apply {
            marginEnd = dp(8)
        })
        btnRow.addView(createMouseButton("ПКМ", Protocol.BTN_RIGHT), LinearLayout.LayoutParams(0, dp(56), 2f))

        layout.addView(btnRow)
        return layout
    }

    private fun createMouseButton(label: String, buttonCode: Byte): TextView {
        val normalBg = roundBg("#252B3D", 14f)
        val pressedBg = roundBg("#A78BFA", 14f)
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = normalBg
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.background = pressedBg
                        (v as TextView).setTextColor(Color.parseColor("#0F111A"))
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        client.sendMouseButton(buttonCode, Protocol.ACT_DOWN)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = normalBg
                        (v as TextView).setTextColor(Color.parseColor("#F1F5F9"))
                        client.sendMouseButton(buttonCode, Protocol.ACT_UP)
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun buildPlaceholderTab(title: String, description: String): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
            background = roundBg("#181C28", 18f)

            addView(TextView(context).apply {
                text = title
                setTextColor(Color.parseColor("#F1F5F9"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = description
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, 0)
            })
        }
    }

    private fun selectTab(index: Int) {
        if (activeTab == 1 && index != 1) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            currentFocus?.let { imm?.hideSoftInputFromWindow(it.windowToken, 0) }
        }
        activeTab = index
        tabViews.forEachIndexed { i, v -> v.visibility = if (i == index) View.VISIBLE else View.GONE }
        tabButtons.forEachIndexed { i, btn ->
            if (i == index) {
                btn.background = roundBg("#A78BFA", 12f)
                btn.setTextColor(Color.parseColor("#0F111A"))
            } else {
                btn.background = roundBg("#181C28", 12f)
                btn.setTextColor(Color.parseColor("#94A3B8"))
            }
        }
    }

    private fun openConnectDialog() {
        ensureLocalNetworkPermission()
        val savedIp = prefs.getString("last_ip", "") ?: ""
        val savedPort = prefs.getInt("last_port", Protocol.DEFAULT_TCP_PORT)
        val savedPin = prefs.getString("last_pin", "") ?: ""

        ConnectDialog.show(this, savedIp, savedPort, savedPin) { ip, port, pin ->
            prefs.edit()
                .putString("last_ip", ip)
                .putInt("last_port", port)
                .putString("last_pin", pin)
                .apply()
            client.connect(ip, port, pin)
        }
    }

    private fun openUpdateDialog() {
        val savedRepo = prefs.getString("github_repo", null)?.takeIf { it.isNotBlank() }
            ?: GitHubUpdateService.DEFAULT_REPO
        val autoCheck = prefs.getBoolean("auto_check_updates", true)
        UpdateDialog.show(this, savedRepo, autoCheck, availableUpdate) { repo, auto ->
            prefs.edit()
                .putString("github_repo", repo)
                .putBoolean("auto_check_updates", auto)
                .apply()
        }
    }

    private fun runSilentUpdateCheckIfEnabled() {
        val repo = prefs.getString("github_repo", null)?.takeIf { it.isNotBlank() }
            ?: GitHubUpdateService.DEFAULT_REPO
        val auto = prefs.getBoolean("auto_check_updates", true)
        if (!auto || !GitHubUpdateService.isValidRepo(repo)) return

        Thread {
            val res = GitHubUpdateService.checkForUpdate(repo)
            if (res.success && res.updateAvailable && res.update != null) {
                mainHandler.post {
                    availableUpdate = res.update
                    updateBtn.background = roundBg("#A78BFA", 18f)
                    updateBtn.setTextColor(Color.parseColor("#0F111A"))
                    Toast.makeText(this, "Доступно обновление Quartz v${res.update.latestVersion}", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun roundBg(hex: String, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(hex))
            cornerRadius = radiusDp * resources.displayMetrics.density
        }
    }

    override fun onConnecting(host: String) {
        statusText.text = "Подключение к $host..."
        latencyText.text = ""
        (statusDot.background as? GradientDrawable)?.setColor(Color.parseColor("#F59E0B"))
    }

    override fun onConnected(hostName: String, hostIp: String) {
        statusText.text = hostName
        (statusDot.background as? GradientDrawable)?.setColor(Color.parseColor("#22C55E"))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDisconnected(reason: String) {
        statusText.text = "Quartz • Подключиться"
        latencyText.text = ""
        (statusDot.background as? GradientDrawable)?.setColor(Color.parseColor("#EF4444"))
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onLatency(ms: Long) {
        latencyText.text = "${ms} ms"
    }

    override fun onError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        if (!client.isConnected) onDisconnected(message)
    }

    override fun onDestroy() {
        client.shutdown()
        super.onDestroy()
    }
}
