package com.fe.fonteditor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fe.fonteditor.font.FontConverter
import com.fe.fonteditor.font.FontReplacer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CharsScreen(
    state: AppState,
    onPickBase: () -> Unit,
    onPickSource: () -> Unit,
    onSave: (String, () -> ByteArray) -> Unit
) {
    val scope = rememberCoroutineScope()
    val base = state.baseModel
    val src = state.sourceModel
    var query by remember { mutableStateOf("") }
    var showList by remember { mutableStateOf(false) }

    val common = remember(base, src) {
        if (base == null || src == null) emptyList()
        else base.cmap.keys.intersect(src.cmap.keys.toSet()).sorted()
    }
    val commonSet = remember(common) { common.toSet() }

    // 输入框里的字符：既是替换范围，也是预览文字（不再分两个框）
    val inputCps = remember(state.replacePreviewText) {
        state.replacePreviewText.mapNotNull { it.code }.toSet()
    }
    val inputHit = remember(inputCps, commonSet) { inputCps.intersect(commonSet) }

    // 真正会被替换的码位
    val targets = remember(commonSet, state.overrideAll, inputHit, state.selectedCps) {
        if (state.overrideAll) commonSet else (inputHit + state.selectedCps.intersect(commonSet))
    }

    val autoName = remember(base, src, targets) {
        if (base == null || src == null) "" else autoReplaceName(base.familyName, src.familyName, targets)
    }
    val shown = remember(common, query) {
        val q = query.trim()
        if (q.isEmpty()) common.take(4000)
        else {
            val cps = q.mapNotNull { ch -> ch.code }
            common.filter { cp -> cps.contains(cp) }.take(200) + common.filter { cp ->
                q.length >= 2 && (cp == q.toIntOrNull())
            }.take(50)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        item { SourceCard("原字体", base?.let { "${it.familyName} · ${it.subFamily}" } ?: "未载入", onPickBase) }
        item { SourceCard("替换源", src?.let { "${it.familyName} · ${it.subFamily}" } ?: "未载入另一支字体", onPickSource) }

        if (base != null && src != null) {

            // 1. 范围：一个输入框，写什么就替换什么
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("替换范围", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                        SwitchRow(
                            label = "全部同码位替换",
                            desc = "打开后两支字体的所有共同字符都会被换（一般用不到，先保持关闭）",
                            checked = state.overrideAll
                        ) { state.overrideAll = it }

                        if (state.overrideAll) {
                            Text(
                                "当前：全部替换，共 ${common.size} 个共同码位。只想换数字/符号请把这个开关关掉。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            OutlinedTextField(
                                value = state.replacePreviewText,
                                onValueChange = { state.replacePreviewText = it.take(120) },
                                label = { Text("要替换的字符（数字 / 英文 / 符号）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { appendPreset(state, "0123456789") }) { Text("+数字") }
                                TextButton(onClick = { appendPreset(state, "abcdefghijklmnopqrstuvwxyz") }) { Text("+小写") }
                                TextButton(onClick = { appendPreset(state, "ABCDEFGHIJKLMNOPQRSTUVWXYZ") }) { Text("+大写") }
                                TextButton(onClick = { appendPreset(state, ",.!?:;()[]{}@#%&+-=*/，。！？：；、“”《》") }) { Text("+符号") }
                                TextButton(onClick = { state.replacePreviewText = "" }) { Text("清空") }
                            }
                            Text(
                                "点 +数字 / +小写 等可累加多组字符，重复字符自动去重，不会清掉已输入的内容",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "输入 ${inputCps.size} 个字符，两支字体都有字形的 ${inputHit.size} 个",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.selectedCps.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "列表里另外勾选了 ${state.selectedCps.size} 个字符",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { state.selectedCps = emptySet() }) { Text("清空勾选") }
                                }
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Text(
                                "这次会替换 ${targets.size} 个字符：" + sampleChars(targets),
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // 2. 预览：同一段文字，修改前 / 修改后
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("替换预览", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                        Text("修改前（原字体）", style = MaterialTheme.typography.labelMedium)
                        ReplacePreview(
                            base = base,
                            source = src,
                            text = state.replacePreviewText,
                            targets = targets,
                            keepAdvance = state.keepAdvance,
                            sizePx = 60f,
                            applySource = false
                        )
                        Text("修改后（替换生效）", style = MaterialTheme.typography.labelMedium)
                        ReplacePreview(
                            base = base,
                            source = src,
                            text = state.replacePreviewText,
                            targets = targets,
                            keepAdvance = state.keepAdvance,
                            sizePx = 60f,
                            applySource = true,
                            contentColor = Color(0xFF1A5CD6)
                        )
                        SwitchRow(
                            label = "保留原字宽",
                            desc = "开启时新字形缩放居中到原字宽，排版不变形",
                            checked = state.keepAdvance
                        ) { state.keepAdvance = it }
                        Text(
                            "蓝色为替换源字形；比例按两支字体 upm 对齐，与导出结果一致。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 3. 应用与导出
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !state.busy,
                            onClick = {
                                val items = targets.map { FontReplacer.Item(it, it) }
                                if (items.isEmpty()) {
                                    state.status = "还没有要替换的字符：先在上面的输入框写数字/字母/符号"
                                } else {
                                    scope.launch {
                                        state.busy = true
                                        state.status = "正在替换 ${items.size} 个字符…"
                                        val r = withContext(Dispatchers.Default) {
                                            runCatching { FontReplacer.replace(base, src, items, state.keepAdvance) }
                                        }
                                        state.busy = false
                                        r.onSuccess { res ->
                                            state.output = res.bytes
                                            // 自动命名：原字体-改替换源-替换范围，例如「1-改2-数字.ttf」
                                            state.outputName = autoReplaceName(base.familyName, src.familyName, targets)
                                            state.status = buildString {
                                                append("替换完成：")
                                                append(res.replaced)
                                                append(" 个字形已写入")
                                                if (res.skipped > 0) {
                                                    append("，")
                                                    append(res.skipped)
                                                    append(" 个因源字体缺字跳过")
                                                }
                                                append("（${res.bytes.size / 1024} KB）")
                                            }
                                        }.onFailure { e ->
                                            state.status = "替换失败：" + (e.message ?: e.javaClass.simpleName)
                                        }
                                    }
                                }
                            }
                        ) {
                            Text(
                                if (state.busy) "处理中…" else "应用替换（${targets.size} 个字符）"
                            )
                        }
                        Text(
                            "导出命名：$autoName",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (state.output != null) {
                            Button(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val out = state.output
                                    if (out != null) {
                                        onSave(state.outputName.ifBlank { "替换.ttf" }) { out }
                                    }
                                }
                            ) { Text("导出替换后的 TTF") }
                            TextButton(onClick = {
                                state.output = null
                                state.outputName = ""
                                state.status = "已丢弃替换结果"
                            }) { Text("丢弃结果") }
                        }
                    }
                }
            }

            // 4. 逐字挑选：默认收起，只有点开才出列表（避免几十万码位把页面撑爆）
            if (!state.overrideAll) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("逐字挑选（可选）", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "共同码位 ${common.size} 个；已勾选 ${state.selectedCps.size} 个。一般用上面的输入框就够了，这里只在要挑个别字时用。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { showList = !showList }) {
                                Text(if (showList) "收起" else "展开")
                            }
                        }
                    }
                }

                if (showList) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it.take(40) },
                                    label = { Text("搜索字符（输入汉字或码位）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = {
                                        state.selectedCps = (state.selectedCps + shown.take(300)).toSet()
                                    }) { Text("选中当前列表") }
                                    TextButton(onClick = { state.selectedCps = emptySet() }) { Text("清空勾选") }
                                }
                                Text(
                                    "列表只显示前 300 个，要更多请用搜索缩小范围",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    items(shown.take(300)) { cp ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = state.selectedCps.contains(cp),
                                onCheckedChange = { on ->
                                    state.selectedCps = if (on) state.selectedCps + cp else state.selectedCps - cp
                                }
                            )
                            Text(
                                text = String(Character.toChars(cp)),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            Text(
                                text = "U+" + cp.toString(16).uppercase().padStart(4, '0'),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Text(
                        "先在「编辑器」页导入原字体，再在这里导入一支替换源字体，就能把源字体的字形替换进来。",
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (state.status.isNotBlank()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Text(state.status, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** 把一组预设字符累加进替换范围：保留已有内容、按字符去重、遵守 120 字上限。 */
private fun appendPreset(state: AppState, addition: String) {
    val sb = StringBuilder(state.replacePreviewText)
    val seen = HashSet<Char>(sb.length + addition.length)
    for (c in sb) seen.add(c)
    for (c in addition) {
        if (sb.length >= 120) break
        if (seen.add(c)) sb.append(c)
    }
    state.replacePreviewText = sb.toString()
}

/** 自动命名：原字体-改替换源-范围.ttf，例如「1-改2-数字.ttf」 */
private fun autoReplaceName(baseName: String, srcName: String, cps: Set<Int>): String =
    FontConverter.sanitize(
        buildString {
            append(baseName.ifBlank { "原字体" })
            append("-改")
            append(srcName.ifBlank { "替换源" })
            append("-")
            append(scopeLabel(cps))
            append(".ttf")
        }.take(80)
    )

/** 替换范围的中文标签，用于自动命名（如「数字」「字母+符号」「汉字」） */
private fun scopeLabel(cps: Set<Int>): String {
    if (cps.isEmpty()) return "无"
    var digit = false
    var upper = false
    var lower = false
    var symbol = false
    var han = false
    var space = false
    for (cp in cps) {
        when {
            cp in 0x30..0x39 -> digit = true
            cp in 0x41..0x5A -> upper = true
            cp in 0x61..0x7A -> lower = true
            cp == 0x20 -> space = true
            cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF -> han = true
            else -> symbol = true
        }
    }
    val parts = ArrayList<String>(5)
    if (han) parts.add("汉字")
    if (digit) parts.add("数字")
    if (upper) parts.add("大写")
    if (lower) parts.add("小写")
    if (symbol) parts.add("符号")
    if (space) parts.add("空格")
    if (parts.isEmpty()) parts.add("字符")
    return parts.joinToString("+")
}

/** 把码位集合展示成一小段示例字符 */
private fun sampleChars(cps: Set<Int>, limit: Int = 24): String {
    if (cps.isEmpty()) return "（无）"
    val sb = StringBuilder()
    var i = 0
    for (cp in cps) {
        if (i >= limit) {
            sb.append("…")
            break
        }
        sb.append(String(Character.toChars(cp)))
        i++
    }
    return sb.toString()
}

@Composable
private fun SourceCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(onClick = onClick) { Text("选择") }
        }
    }
}

@Composable
private fun SwitchRow(label: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
