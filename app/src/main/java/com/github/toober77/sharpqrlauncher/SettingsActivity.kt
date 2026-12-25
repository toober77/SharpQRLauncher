package com.github.toober77.sharpqrlauncher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView

/**
 * 設定頁：長按 app 圖示 →「設定與更新」（play 版為「設定」）進入。
 * 共用框架：顯示目前版本、黑幕權限、建立直開桌面捷徑。
 * 更新區塊由各 flavor 的 [UpdateSection] 提供：github 版動態加入檢查更新 UI，play 版為 no-op。
 * 點圖示／小工具開 QR 掃描不會經過這裡。
 */
class SettingsActivity : Activity() {
    private lateinit var overlayStatus: TextView
    private lateinit var overlayBtn: Button
    private lateinit var updateSection: UpdateSection

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        overlayStatus = findViewById(R.id.overlay_status)
        overlayBtn = findViewById(R.id.overlay_btn)

        findViewById<TextView>(R.id.version_text).text = getString(R.string.settings_version, currentVersion())

        overlayBtn.setOnClickListener { openOverlaySettings() }
        findViewById<Button>(R.id.pin_btn).setOnClickListener { LaunchActivity.requestPin(this) }

        updateSection = UpdateSection(this)
        updateSection.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        updateSection.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        refreshOverlay()
        updateSection.onResume()
    }

    override fun onDestroy() {
        updateSection.onDestroy()
        super.onDestroy()
    }

    private fun currentVersion(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (_: Exception) { "?" }

    private fun refreshOverlay() {
        val granted = Settings.canDrawOverlays(this)
        overlayStatus.setText(if (granted) R.string.overlay_granted else R.string.overlay_not_granted)
        overlayBtn.setText(if (granted) R.string.overlay_change else R.string.overlay_open)
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) } catch (_: Exception) {}
        }
    }
}
