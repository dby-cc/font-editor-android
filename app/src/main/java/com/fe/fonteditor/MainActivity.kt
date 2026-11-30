package com.fe.fonteditor

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.fe.fonteditor.store.Prefs
import com.fe.fonteditor.ui.AppShell
import com.fe.fonteditor.ui.AppState
import com.fe.fonteditor.ui.FontEditorTheme

/**
 * 字体编辑器 · 原生 Android 版
 *
 * 作者：酷安 @俺从不骗人
 * 原型：https://fonteditor.692718.xyz/
 * 纯 Kotlin + Jetpack Compose 实现，字体处理全部在本地完成。
 */
class MainActivity : ComponentActivity() {

    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = AppState()
        state.themeMode = Prefs.getString(this, "theme", "system")
        state.exportPrefix = Prefs.getString(this, "export_prefix", "")
        state.records = Prefs.records(this)

        // 边到边：状态栏/导航栏透明，页面渐变一直铺到屏幕边缘
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }

        setContent {
            FontEditorTheme(mode = state.themeMode) {
                AppShell(state)
            }
        }
    }
}
