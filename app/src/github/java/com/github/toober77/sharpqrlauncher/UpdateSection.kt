package com.github.toober77.sharpqrlauncher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors

/**
 * github 版的更新區塊：在設定頁動態加入「檢查更新」UI 與互動邏輯。
 * 只有使用者按「檢查更新」才會連網；不會自動檢查。
 */
class UpdateSection(private val activity: Activity) {
    private lateinit var checkBtn: Button
    private lateinit var statusText: TextView
    private lateinit var notesText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var installBtn: Button

    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var destroyed = false
    private var busy = false
    private var pending: ReleaseInfo? = null
    /** 已下載、等待「允許安裝未知應用程式」授權後安裝的 APK。 */
    private var awaitingPermissionApk: String? = null

    private val updatesDir: File get() = File(activity.cacheDir, "updates")

    fun onCreate(savedInstanceState: Bundle?) {
        val inflater = LayoutInflater.from(activity)
        val header = activity.findViewById<ViewGroup>(R.id.update_header)
        inflater.inflate(R.layout.update_header, header, true)
        val container = activity.findViewById<ViewGroup>(R.id.update_container)
        inflater.inflate(R.layout.update_section, container, true)

        checkBtn = container.findViewById(R.id.check_btn)
        statusText = container.findViewById(R.id.status_text)
        notesText = container.findViewById(R.id.notes_text)
        progress = container.findViewById(R.id.progress)
        installBtn = container.findViewById(R.id.install_btn)

        awaitingPermissionApk = savedInstanceState?.getString(KEY_AWAITING)

        checkBtn.setOnClickListener { checkUpdate() }
        installBtn.setOnClickListener { pending?.let { downloadAndInstall(it) } }
    }

    fun onSaveInstanceState(outState: Bundle) {
        awaitingPermissionApk?.let { outState.putString(KEY_AWAITING, it) }
    }

    fun onResume() {
        val path = awaitingPermissionApk
        if (path != null && activity.packageManager.canRequestPackageInstalls()) {
            awaitingPermissionApk = null
            val f = File(path)
            if (f.exists()) install(f)
        }
    }

    fun onDestroy() {
        destroyed = true
        executor.shutdownNow()
    }

    private fun currentVersion(): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "?"
    } catch (_: Exception) { "?" }

    private fun ui(block: () -> Unit) { if (!destroyed) activity.runOnUiThread { if (!destroyed) block() } }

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
                    statusText.text = activity.getString(R.string.update_available, result.display)
                    if (result.notes.isNotBlank()) {
                        notesText.text = result.notes
                        notesText.visibility = View.VISIBLE
                    }
                    if (result.apkUrl != null) {
                        pending = result
                        installBtn.visibility = View.VISIBLE
                    } else {
                        statusText.text = activity.getString(R.string.update_available_no_apk, result.display)
                    }
                } else {
                    statusText.text = activity.getString(R.string.update_latest, "v" + UpdateChecker.stripV(current))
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
                            statusText.text = activity.getString(R.string.update_downloading, pct)
                        }
                    }
                }
                true
            } catch (_: Exception) { false }
            ui {
                setBusy(false)
                progress.visibility = View.GONE
                if (ok && dest.exists()) {
                    statusText.text = activity.getString(R.string.update_downloaded, info.display)
                    install(dest)
                } else {
                    statusText.setText(R.string.update_download_failed)
                }
            }
        }
    }

    private fun install(apk: File) {
        val pm = activity.packageManager
        if (!pm.canRequestPackageInstalls()) {
            awaitingPermissionApk = apk.absolutePath
            statusText.setText(R.string.update_need_install_permission)
            Toast.makeText(activity, R.string.update_need_install_permission, Toast.LENGTH_LONG).show()
            try {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
            } catch (_: Exception) {
                awaitingPermissionApk = null
            }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apk)
            activity.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            statusText.setText(R.string.update_install_failed)
        }
    }

    companion object { private const val KEY_AWAITING = "awaiting_permission_apk" }
}
