package com.fe.fonteditor.store

import android.content.Context
import org.json.JSONArray

/** 轻量本地记录（操作日志、界面偏好），用 SharedPreferences + JSON 保存 */
object Prefs {
    private const val FILE = "font_editor_prefs"
    private const val KEY_RECORDS = "records"
    private const val MAX_RECORDS = 60

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun records(ctx: Context): List<String> {
        val raw = sp(ctx).getString(KEY_RECORDS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.optString(it, "") }.filter { it.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun addRecord(ctx: Context, line: String): List<String> {
        val list = records(ctx).toMutableList()
        list.add(0, line)
        while (list.size > MAX_RECORDS) list.removeAt(list.size - 1)
        save(ctx, list)
        return list
    }

    fun clearRecords(ctx: Context): List<String> {
        save(ctx, emptyList())
        return emptyList()
    }

    private fun save(ctx: Context, list: List<String>) {
        val arr = JSONArray()
        for (s in list) arr.put(s)
        sp(ctx).edit().putString(KEY_RECORDS, arr.toString()).apply()
    }

    fun getString(ctx: Context, key: String, def: String): String =
        sp(ctx).getString(key, def) ?: def

    fun putString(ctx: Context, key: String, value: String) {
        sp(ctx).edit().putString(key, value).apply()
    }

    fun getFloat(ctx: Context, key: String, def: Float): Float = sp(ctx).getFloat(key, def)

    fun putFloat(ctx: Context, key: String, value: Float) {
        sp(ctx).edit().putFloat(key, value).apply()
    }
}
