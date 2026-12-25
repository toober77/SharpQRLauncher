package com.github.toober77.sharpqrlauncher

import android.app.Activity
import android.os.Bundle

/**
 * play 版的更新區塊：空實作。
 * 不加入任何更新 UI，不含自我更新程式，也不會連網。
 */
class UpdateSection(@Suppress("UNUSED_PARAMETER") activity: Activity) {
    fun onCreate(savedInstanceState: Bundle?) {}
    fun onSaveInstanceState(outState: Bundle) {}
    fun onResume() {}
    fun onDestroy() {}
}
