package com.fe.fonteditor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.fe.fonteditor.font.ContainerType
import com.fe.fonteditor.font.FontBaker
import com.fe.fonteditor.font.FontConverter
import com.fe.fonteditor.font.FontModel
import com.fe.fonteditor.font.SfntFont

@Composable
fun EditorScreen(
    state: AppState,
    onPick: () -> Unit,
    onSave: (String, () -> ByteArray) -> Unit,
    onMerge: () -> Unit = {},
    onUnpack: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ImportCard(state, onPick)
        if (state.candidates.size > 1) CandidateCard(state)
        if (state.candidates.size > 1) UnpackCard(state, onUnpack)
        if (state.candidates.size > 1) MergeCard(state, onMerge)
        if (state.baseFont != null) ConvertBar(state, onSave)

        val model = state.baseFont?.model
        if (model == null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("还没有载入字体", fontWeight = FontWeight.SemiBold)
                    Text(
                        "支持 .ttf / .otf / .ttc / .mtz / .hwt。TTC 会自动拆成多支子字体，MTZ/HWT 会解包出内部字体，选中一支即可预览并导出为单字体 TTF。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            InfoCard(state, model)
            PreviewCard(state, model)
            ExportCard(state, onSave)
        }

        StatusCard(state)
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun ImportCard(state: AppState, onPick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (state.baseFont == null) "导入字体" else "已载入字体",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = state.baseFont?.let {
                        "${it.model.familyName} · ${it.model.subFamily} · ${it.model.fontKind}"
                    } ?: "TTF / OTF / TTC / MTZ / HWT",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(onClick = onPick) { Text(if (state.baseFont == null) "选择文件" else "换一个") }
        }
    }
}

@Composable
private fun CandidateCard(state: AppState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "容器内共 ${state.candidates.size} 支字体（来源：${state.container.name}）",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.candidates.forEachIndexed { index, f ->
                    FilterChip(
                        selected = state.pickedIndex == index,
                        onClick = {
                            val m = runCatching { FontModel(SfntFont.parse(f.bytes)) }.getOrNull()
                            if (m != null) {
                                state.pickedIndex = index
                                state.baseFont = LoadedFont(f.label, f.fileName, f.bytes, m)
                                state.resetForNewFont()
                                state.status = "已切换到：${m.familyName} ${m.subFamily}"
                            }
                        },
                        label = { Text(f.label.take(20)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MergeCard(state: AppState, onMerge: () -> Unit) {
    val baseLabel = state.candidates.getOrNull(state.pickedIndex)?.label ?: "第一支"
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "合并成一支字体",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "把容器里的 ${state.candidates.size} 支字体并成一支 TTF：以「${baseLabel}」为基座，" +
                    "其余字体只补基座缺的码位，字重、名称、度量都沿用基座。适合 Magisk 字体模块那种" +
                    "英文 / 中文 / 符号分开装的场景。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onMerge,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.busy) "合并中…" else "合并 ${state.candidates.size} 支 → 单支 TTF")
            }
            Text(
                "基座要在上面那排里切；CFF 轮廓的字体没有 glyf 表，不能当基座，也只能被跳过。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ConvertBar(state: AppState, onSave: (String, () -> ByteArray) -> Unit) {
    val f = state.baseFont ?: return
    val ct = state.container
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "字体转换",
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        FontConverter.containerLabel(ct, f.fileName) + " → 单字体 TTF",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(onClick = {
                    val base = FontConverter.baseName(f.fileName).ifBlank { "font" }
                    onSave("$base-转换.ttf") { FontConverter.toTrueType(f.bytes) }
                }) { Text("→ TTF") }
            }
            Text(
                when (ct) {
                    ContainerType.TTC -> "TTC 已拆成 ${state.candidates.size} 支，先在「容器内字体」切换，再点转换"
                    ContainerType.MTZ, ContainerType.ZIP -> "压缩包已解出 ${state.candidates.size} 支字体，切换后再转换"
                    ContainerType.OTF -> "OTF 若是 glyf 轮廓可直接转；CFF 轮廓要重画字形，会明确提示不支持"
                    else -> "重新打包成标准单字体 TTF"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun InfoCard(state: AppState, model: FontModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("字体信息", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
            InfoLine("家族名", model.familyName)
            InfoLine("子家族", model.subFamily)
            InfoLine("完整名", model.fullName)
            InfoLine("轮廓类型", model.fontKind)
            InfoLine("UPM / 字形数", "${model.unitsPerEm} / ${model.numGlyphs}")
            InfoLine("原字重（${model.weightSource}）", "${model.weightClass}")
            InfoLine(
                "命名里的字重",
                model.namedWeight?.let { "$it" } ?: "未标注"
            )
            InfoLine("上伸 / 下伸", "${model.ascent} / ${model.descent}")
            InfoLine("可预览字符", "${model.cmap.size}")
            InfoLine("表数量", "${state.baseFont?.model?.sfnt?.tables?.size ?: 0}")
            Text(
                "说明：字体文件里没有“字号”这个字段，只有一个设计单位 em（UPM）和上伸/下伸；" +
                    "字号是排版时才定的。所以这里只能读出字体的字重与 em，导出的字号是把这个 em 整体缩放后写进轮廓。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun PreviewCard(state: AppState, model: FontModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = state.showOriginal,
                    onClick = { state.showOriginal = true },
                    label = { Text("原字体") }
                )
                FilterChip(
                    selected = !state.showOriginal,
                    onClick = { state.showOriginal = false },
                    label = { Text("修改后") }
                )
            }

            // 原字体自身的度量信息，改之前先看清底子
            Text(
                "原字体：字重 ${model.weightClass}（${model.weightSource}） · em ${model.unitsPerEm} · 上伸 ${model.ascent} / 下伸 ${model.descent} · ${model.fontKind}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "原字体字距：汉字 ${fmtSpacing(model.spacingCjk)}‰ · 数字 ${fmtSpacing(model.spacingDigits)}‰ · " +
                    "字母 ${fmtSpacing(model.spacingLatin)}‰（步进 − 墨迹宽，200 个字采样平均）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val base = state.baseWeight
            val hint = when {
                state.showOriginal -> "原字体：粗细停在它自带的 ${base.toInt()}，只改字号/字距"
                state.weight.toInt() == base.toInt() ->
                    "修改后：粗细=${base.toInt()}，与原字体一致；滑杆基准点就是这支字体的原始字重"
                state.weight > base ->
                    "修改后：粗细 ${state.weight.toInt()}（在原始 ${base.toInt()} 之上 +${(state.weight - base).toInt()}）"
                else ->
                    "修改后：粗细 ${state.weight.toInt()}（比原始 ${base.toInt()} 细 ${(base - state.weight).toInt()}）"
            }
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "当前参数：字号 ${state.sizePx.toInt()} · 粗细 ${(if (state.showOriginal) base else state.weight).toInt()} · 字距 ${state.spacingPx.toInt()}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium
            )

            FontPreview(
                model = model,
                text = state.previewText,
                sizePx = state.sizePx,
                weight = if (state.showOriginal) base else state.weight,
                spacingPx = state.spacingPx,
                baseWeight = base
            )

            Text(
                "预览按屏幕像素画，所以 70 左右就是手机上正文的大小；字号滑杆调的是相对大小，" +
                    "真正写进字体的是你设的这个值，跟预览观感无关。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SliderRow("字号", state.sizePx, 10f, 200f) { state.sizePx = it }
            SliderRow(
                label = "粗细",
                value = if (state.showOriginal) base else state.weight,
                min = 100f,
                max = 900f,
                enabled = !state.showOriginal
            ) { state.weight = it }
            SliderRow("字距", state.spacingPx, -20f, 80f) { state.spacingPx = it }
            Text(
                "字距是在原字体自带留白（汉字 ${fmtSpacing(model.spacingCjk)}‰）之上再叠加，" +
                    "填 0 就是沿用原字体的间距。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = state.previewText,
                onValueChange = { state.previewText = it.take(300) },
                label = { Text("预览文字") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3
            )
        }
    }
}

private fun fmtSpacing(v: Float): String {
    val r = kotlin.math.round(v)
    return if (r.toInt() == 0) "~0" else r.toInt().toString()
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    enabled: Boolean = true,
    step: Float = 10f,
    onChange: (Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    // 当前值：允许按钮/输入框给出 5 这类不在 10 格上的值
    val current = value.coerceIn(min, max)
    val stepsCount = (((max - min) / step).toInt() - 1).coerceAtLeast(0)

    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(current.toInt().toString()) }
    // 外部（滑杆 / 按钮）改值时同步输入框，但正在输入时不打断
    LaunchedEffect(current) {
        if (!focused) text = current.toInt().toString()
    }

    fun apply(v: Float) {
        val c = v.coerceIn(min, max)
        onChange(c)
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StepButton("−5", enabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    apply(current - 5f)
                }
                NumberField(
                    text = text,
                    enabled = enabled,
                    onTextChange = { raw ->
                        val filtered = raw.filter { it.isDigit() || it == '-' }.take(4)
                        text = filtered
                        val n = filtered.toIntOrNull()
                        if (n != null) apply(n.toFloat())
                    },
                    onFocusChange = { focused = it }
                )
                StepButton("+5", enabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    apply(current + 5f)
                }
            }
        }
        Slider(
            value = current,
            onValueChange = { raw ->
                val s = (kotlin.math.round(raw / step) * step).coerceIn(min, max)
                if (s != current) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onChange(s)
            },
            valueRange = min..max,
            steps = stepsCount,
            enabled = enabled
        )
    }
}

@Composable
private fun StepButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(width = 44.dp, height = 34.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** 与 StepButton 等高（34dp）的紧凑数字输入框 */
@Composable
private fun NumberField(
    text: String,
    enabled: Boolean,
    onTextChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(width = 64.dp, height = 34.dp)
            .border(
                width = 1.dp,
                color = if (enabled) colors.outline else colors.outlineVariant,
                shape = RoundedCornerShape(8.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            singleLine = true,
            enabled = enabled,
            textStyle = MaterialTheme.typography.labelMedium.copy(
                color = colors.onSurface,
                textAlign = TextAlign.Center
            ),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}

@Composable
private fun ExportCard(state: AppState, onSave: (String, () -> ByteArray) -> Unit) {
    var manual by remember(state.baseFont, state.output) { mutableStateOf(state.outputName) }

    val baseW = state.baseWeight.toInt()
    val sizeVal = state.sizePx.toInt()
    val weightVal = if (state.showOriginal) baseW else state.weight.toInt()
    val spacingVal = state.spacingPx.toInt()
    val tweak = !state.showOriginal &&
        !FontBaker.isPlain(state.sizePx, weightVal, state.spacingPx, baseW)

    val baseName = (state.baseFont?.fileName ?: "font.ttf").substringBeforeLast('.').ifBlank { "font" }
    val autoName = buildString {
        append(baseName)
        if (tweak) {
            if (sizeVal != FontBaker.NEUTRAL_SIZE.toInt()) append("-大小").append(sizeVal)
            when {
                weightVal > baseW -> append("-粗").append(weightVal)
                weightVal < baseW -> append("-细").append(weightVal)
            }
            if (spacingVal != 0) append("-字距").append(spacingVal)
        }
        append(".ttf")
    }
    val shown = manual.ifBlank { autoName }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("导出", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    state.output != null -> "导出的是替换后的字体。"
                    tweak -> "会把「大小 $sizeVal / 粗细 $weightVal（原始 $baseW）/ 字距 $spacingVal」真正写进字体轮廓再导出。"
                    state.candidates.size > 1 -> "将把选中的那支子字体导出为单字体 TTF。"
                    else -> "原字体重新打包为 TTF 导出。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = shown,
                onValueChange = { manual = it.take(80) },
                label = { Text("文件名（自动带大小/粗细）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !state.busy,
                    onClick = {
                    val src = state.output ?: state.baseFont?.bytes
                    if (src == null) {
                        state.status = "还没有可导出的字体"
                        return@Button
                    }
                    val name = if (manual.ifBlank { autoName }.endsWith(".ttf")) {
                        manual.ifBlank { autoName }
                    } else {
                        manual.ifBlank { autoName } + ".ttf"
                    }
                    val bake = tweak
                    val isOtf = state.container == ContainerType.OTF
                    val sz = state.sizePx
                    val wt = weightVal
                    val sp = state.spacingPx
                    // 真正的转换在后台线程里做，避免大字体卡住界面
                    onSave(name) {
                        var b = src
                        if (isOtf) b = FontConverter.toTrueType(b)
                        if (bake) b = FontBaker.bake(b, sz, wt, sp, baseW)
                        b
                    }
                }) { Text(if (state.busy) "处理中…" else "导出 TTF") }
                if (state.output != null) {
                    TextButton(onClick = {
                        state.output = null
                        state.outputName = ""
                        state.status = "已恢复为原始字体"
                    }) { Text("丢弃替换结果") }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(state: AppState) {
    if (state.status.isBlank()) return
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Text(
            text = state.status,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall
        )
    }
}
