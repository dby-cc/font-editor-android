package com.fe.fonteditor.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fe.fonteditor.AppMeta
import com.fe.fonteditor.store.Prefs

@Composable
fun SettingsScreen(state: AppState, ctx: Context) {
    var prefix by remember { mutableStateOf(state.exportPrefix) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("外观", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.themeMode == "system",
                        onClick = { state.themeMode = "system"; Prefs.putString(ctx, "theme", "system") },
                        label = { Text("跟随系统") }
                    )
                    FilterChip(
                        selected = state.themeMode == "light",
                        onClick = { state.themeMode = "light"; Prefs.putString(ctx, "theme", "light") },
                        label = { Text("浅色") }
                    )
                    FilterChip(
                        selected = state.themeMode == "dark",
                        onClick = { state.themeMode = "dark"; Prefs.putString(ctx, "theme", "dark") },
                        label = { Text("深色") }
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("导出", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = prefix,
                    onValueChange = {
                        prefix = it.take(30)
                        state.exportPrefix = prefix
                        Prefs.putString(ctx, "export_prefix", prefix)
                    },
                    label = { Text("文件名前缀（可留空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "只影响界面里预填的导出文件名，不会改动字体内部名称。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val model = state.baseModel
        if (model != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("当前字体", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                    SettingLine("家族名", model.familyName)
                    SettingLine("子家族", model.subFamily)
                    SettingLine("版本", model.versionString.ifBlank { "—" })
                    SettingLine("版权", model.copyright.ifBlank { "—" }.take(60))
                    SettingLine("UPM", model.unitsPerEm.toString())
                    SettingLine("字形数", model.numGlyphs.toString())
                    SettingLine("轮廓", model.fontKind)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        "操作记录",
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    TextButton(onClick = { state.records = Prefs.clearRecords(ctx) }) { Text("清空") }
                }
                if (state.records.isEmpty()) {
                    Text(
                        "还没有记录。导入 / 导出字体会自动记在这里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.records.take(20).forEach { r ->
                        Text(r, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("关于", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        "作者",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(AppMeta.AUTHOR, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        "版本",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${AppMeta.VERSION_NAME}（versionCode ${AppMeta.VERSION_CODE}）",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(
                    "字体编辑器 · 原生实现\n" +
                        "功能：TTF 字号/粗细预览与烘焙（轮廓外扩加粗）、TTC/MTZ/HWT/OTF→TTF 转换、" +
                        "字形替换（含修改前/修改后双预览）、自动命名与操作记录。\n" +
                        "全部处理在本机完成，不上传任何字体文件。\n" +
                        "欢迎在酷安找 @俺从不骗人 反馈问题。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}
