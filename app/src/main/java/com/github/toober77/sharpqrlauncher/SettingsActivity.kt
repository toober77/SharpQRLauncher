package com.github.toober77.sharpqrlauncher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors

/**
 * 設定與更新頁：長按 app 圖示 →「設定與更新」進入。
 * 只有在這個頁面按「檢查更新」才會連網；點圖示／小工具開 QR 掃描不會經過這裡。
 */
class SettingsActivity : Activity() {
    private lateinit var versionText: TextView
    private lateinit var checkBtn: Button
    private lateinit var statusText: TextView
    private lateinit var notesText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var installBtn: Button
    private lateinit var overlayStatus: TextView
    private lateinit var overlayBtn: Button

    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var destroyed = false
    private var busy = false
    private var pending: ReleaseInfo? = null
    /** 已下載、等待「允許安裝未知應用程式」授權後安裝的 APK。 */
    private var awaitingPermissionApk: String? = null

    private val updatesDir: File get() = File(cacheDir, "updates")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        versionText = findViewById(R.id.version_text)
        checkBtn = findViewById(R.id.check_btn)
        statusText = findViewById(R.id.status_text)
        notesText = findViewById(R.id.notes_text)
        progress = findViewById(R.id.progress)
        installBtn = findViewById(R.id.install_btn)
        overlayStatus = findViewById(R.id.overlay_status)
        overlayBtn = findViewById(R.id.overlay_btn)

        versionText.text = getString(R.string.settings_version, currentVersion())
        awaitingPermissionApk = savedInstanceState?.getString(KEY_AWAITING)

        checkBtn.setOnClickListener { checkUpdate() }
        installBtn.setOnClickListener { pending?.let { downloadAndInstall(it) } }
        overlayBtn.setOnClickListener { openOverlaySettings() }
        findViewById<Button>(R.id.pin_btn).setOnClickListener { LaunchActivity.requestPin(this) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        awaitingPermissionApk?.let { outState.putString(KEY_AWAITING, it) }
    }

    override fun onResume() {
        super.onResume()
        refreshOverlay()
        val path = awaitingPermissionApk
        if (path != null && packageManager.canRequestPackageInstalls()) {
            awaitingPermissionApk = null
            val f = File(path)
            if (f.exists()) install(f)
        }
    }

    override fun onDestroy() {
        destroyed = true
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun currentVersion(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (_: Exception) { "?" }

    private fun ui(block: () -> Unit) { if (!destroyed) runOnUiThread { if (!destroyed) block() } }

    private fun setBusy(b: Boolean) {
        busy = b
        checkBtn.isEnabled = !b
        installBtn.isEnabled = !b
    }

    private fun checkUpdate() {
        if (busy) return
        setBusy(true)
        pending = null
        installBtn.visibility = View.GONE
        notesText.visibility = View.GONE
        progress.visibility = View.GONE
        statusText.setText(R.string.update_checking)
        val current = currentVersion()
        executor.execute {
            val result = try { UpdateChecker.fetchLatest() } catch (_: Exception) { null }
            ui {
                setBusy(false)
                if (result == null) {
                    statusText.setText(R.string.update_failed)
                } else if (UpdateChecker.isNewer(result.tag, current)) {
                    statusText.text = getString(R.string.update_available, result.display)
                    if (result.notes.isNotBlank()) {
                        notesText.text = result.notes
                        notesText.visibility = View.VISIBLE
                    }
                    if (result.apkUrl != null) {
                        pending = result
                        installBtn.visibility = View.VISIBLE
                    } else {
                        statusText.text = getString(R.string.update_available_no_apk, result.display)
                    }
                } else {
                    statusText.text = getString(R.string.update_latest, "v" + UpdateChecker.stripV(current))
                }
            }
        }
    }

    private fun downloadAndInstall(info: ReleaseInfo) {
        val url = info.apkUrl ?: return
        if (busy) return
        setBusy(true)
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        statusText.setText(R.string.update_downloading_unknown)
        executor.execute {
            val dest = File(updatesDir, "SharpQRLauncher-" + info.display + ".apk")
            val ok = try {
                updatesDir.listFiles()?.forEach { it.delete() }
                UpdateChecker.download(url, dest, { destroyed }) { pct ->
                    ui {
                        if (pct < 0) {
                            progress.isIndeterminate = true
                        } else {
                            progress.isIndeterminate = false
                            progress.progress = pct
                            statusText.text = getString(R.string.update_downloading, pct)
                        }
                    }
                }
                true
            } catch (_: Exception) { false }
            ui {
                setBusy(false)
                progress.visibility = View.GONE
                if (ok && dest.exists()) {
                    statusText.text = getString(R.string.update_downloaded, info.display)
                    install(dest)
                } else {
                    statusText.setText(R.string.update_download_failed)
                }
            }
        }
    }

    private fun install(apk: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            awaitingPermissionApk = apk.absolutePath
            statusText.setText(R.string.update_need_install_permission)
            Toast.makeText(this, R.string.update_need_install_permission, Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                awaitingPermissionApk = null
            }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apk)
            startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            statusText.setText(R.string.update_install_failed)
        }
    }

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

    companion object { private const val KEY_AWAITING = "awaiting_permission_apk" }
}
