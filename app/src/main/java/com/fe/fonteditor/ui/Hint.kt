package com.fe.fonteditor.ui

import android.content.Context
import android.widget.Toast

/** 统一的操作完成提示 */
object Hint {
    fun show(ctx: Context, message: String) {
        try {
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            // 忽略：部分后台线程上下文不保证有界面
        }
    }
}
