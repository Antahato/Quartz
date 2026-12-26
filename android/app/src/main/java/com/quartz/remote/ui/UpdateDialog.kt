package com.quartz.remote.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.quartz.remote.update.GitHubUpdateService
import com.quartz.remote.update.UpdateInfo

object UpdateDialog {

    fun show(
        activity: Activity,
        savedRepo: String,
        autoCheck: Boolean,
        preloadedUpdate: UpdateInfo?,
        onSaveSettings: (repo: String, autoCheck: Boolean) -> Unit
    ) {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val mainHandler = Handler(Looper.getMainLooper())

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            setBackgroundColor(Color.parseColor("#181C28"))
        }

        val title = TextView(activity).apply {
            text = "Обновления Quartz (v${GitHubUpdateService.CURRENT_VERSION})"
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(title)

        val repoLabel = TextView(activity).apply {
            text = "GitHub репозиторий (owner/repo)"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, dp(4))
        }
        root.addView(repoLabel)

        val repoEdit = EditText(activity).apply {
            hint = "owner/Quartz"
            setText(savedRepo)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#64748B"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F111A"))
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor("#334155"))
            }
        }
        root.addView(repoEdit)

        val autoBox = CheckBox(activity).apply {
            text = "Автопроверка при запуске"
            isChecked = autoCheck
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(autoBox)

        val statusText = TextView(activity).apply {
            text = if (preloadedUpdate != null) {
                "Доступна версия v${preloadedUpdate.latestVersion} (${preloadedUpdate.assetName})"
            } else if (savedRepo.isBlank()) {
                "Укажите GitHub-репозиторий для проверки релизов"
            } else {
                "Нажмите «Проверить» для поиска новой версии"
            }
            setTextColor(if (preloadedUpdate != null) Color.parseColor("#60A5FA") else Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(4), 0, dp(6))
        }
        root.addView(statusText)

        val notesText = TextView(activity).apply {
            text = preloadedUpdate?.releaseNotes?.take(400) ?: ""
            visibility = if (text.isNotEmpty()) View.VISIBLE else View.GONE
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F111A"))
                cornerRadius = 8f * density
            }
        }
        root.addView(notesText)

        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        root.addView(progressBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        var foundUpdate: UpdateInfo? = preloadedUpdate

        val actionBtn = Button(activity).apply {
            text = if (preloadedUpdate != null) "Скачать и установить v${preloadedUpdate.latestVersion}" else "Проверить обновления"
            isAllCaps = false
            setTextColor(Color.parseColor("#0F111A"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#A78BFA"))
                cornerRadius = 10f * density
            }
        }
        root.addView(actionBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })

        val dialog = AlertDialog.Builder(activity)
            .setView(root)
            .setNegativeButton("Закрыть") { _, _ ->
                onSaveSettings(repoEdit.text.toString().trim(), autoBox.isChecked)
            }
            .create()

        actionBtn.setOnClickListener {
            val repo = repoEdit.text.toString().trim()
            onSaveSettings(repo, autoBox.isChecked)

            val upd = foundUpdate
            if (upd != null) {
                actionBtn.isEnabled = false
                progressBar.visibility = View.VISIBLE
                progressBar.progress = 0
                statusText.text = "Загрузка ${upd.assetName}..."
                statusText.setTextColor(Color.parseColor("#60A5FA"))

                Thread {
                    try {
                        val file = GitHubUpdateService.downloadApk(activity, upd) { pct, rec, _ ->
                            mainHandler.post {
                                progressBar.progress = pct
                                val mb = rec / (1024.0 * 1024.0)
                                statusText.text = "Загрузка: $pct% (${String.format("%.1f", mb)} МБ)"
                            }
                        }
                        mainHandler.post {
                            actionBtn.isEnabled = true
                            val launched = GitHubUpdateService.installApk(activity, file)
                            if (!launched) {
                                statusText.text = "Разрешите установку из этого источника и нажмите кнопку ещё раз"
                                Toast.makeText(activity, "Разрешите установку APK для Quartz", Toast.LENGTH_LONG).show()
                            } else {
                                dialog.dismiss()
                            }
                        }
                    } catch (e: Exception) {
                        mainHandler.post {
                            actionBtn.isEnabled = true
                            progressBar.visibility = View.GONE
                            statusText.text = "Ошибка загрузки: ${e.message}"
                            statusText.setTextColor(Color.parseColor("#EF4444"))
                        }
                    }
                }.start()
                return@setOnClickListener
            }

            actionBtn.isEnabled = false
            statusText.text = "Проверка GitHub Releases..."
            statusText.setTextColor(Color.parseColor("#94A3B8"))

            Thread {
                val res = GitHubUpdateService.checkForUpdate(repo)
                mainHandler.post {
                    if (!dialog.isShowing) return@post
                    actionBtn.isEnabled = true
                    statusText.text = res.message
                    if (res.success && res.updateAvailable && res.update != null) {
                        foundUpdate = res.update
                        statusText.setTextColor(Color.parseColor("#60A5FA"))
                        if (res.update.releaseNotes.isNotEmpty()) {
                            notesText.text = res.update.releaseNotes.take(400)
                            notesText.visibility = View.VISIBLE
                        }
                        actionBtn.text = "Скачать и установить v${res.update.latestVersion}"
                    } else if (res.success) {
                        statusText.setTextColor(Color.parseColor("#22C55E"))
                    } else {
                        statusText.setTextColor(Color.parseColor("#EF4444"))
                    }
                }
            }.start()
        }

        dialog.show()
    }
}
