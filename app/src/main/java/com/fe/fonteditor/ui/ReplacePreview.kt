package com.fe.fonteditor.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fe.fonteditor.font.FontModel
import com.fe.fonteditor.font.GlyphData

/**
 * 字形替换的预览：同一段文字，按“是否替换”渲染两遍。
 *
 * applySource = false → 原字体（修改前）
 * applySource = true  → 命中 targets 的字符用替换源字形（修改后），其余仍用原字体
 *
 * 版式与编辑器预览一致：画布固定高度（默认 118dp，同网页）、内容居中，
 * 装不下时整体等比缩小，不折行外侧、不裁字。字号 N 等于 N dp。
 */
@Composable
fun ReplacePreview(
    base: FontModel,
    source: FontModel?,
    text: String,
    targets: Set<Int>,
    keepAdvance: Boolean,
    sizePx: Float,
    applySource: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 118.dp,
    background: Color = Color(0xFFF7F8FA),
    contentColor: Color = Color(0xFF111111)
) {
    val metrics = LocalDensity.current
    val density = metrics.density
    val fontScale = metrics.fontScale
    if (base.unitsPerEm <= 0) return
    val upm = base.unitsPerEm.toFloat()

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availW = constraints.maxWidth.toFloat()
        val hPad = 12f * density
        val vPad = 9f * density
        val contentW = (availW - hPad * 2f).coerceAtLeast(1f)
        val boxH = height.value * density

        val em0 = sizePx * density * fontScale
        val k0 = em0 / upm

        val srcScale = if (source != null && source.unitsPerEm > 0) upm / source.unitsPerEm.toFloat() else 1f

        // 逐字取最终要画的字形与字宽（替换命中时换成源字体字形）
        val chars = ArrayList<Item>()
        for (ch in text) {
            if (ch == '\r') continue
            if (ch == '\n') { chars.add(Item(null, 0f, true)); continue }
            val cp = ch.code
            val bgGid = base.gidOf(cp)
            var glyph: GlyphData? = if (bgGid == 0) null else base.glyph(bgGid)
            var advUnits = if (bgGid == 0) upm * 0.5f else base.advance(bgGid).toFloat()
            if (applySource && source != null && cp in targets) {
                val sgGid = source.gidOf(cp)
                if (sgGid > 0) {
                    val bAdv = advUnits
                    val sAdv = source.advance(sgGid).toFloat() * srcScale
                    val dx = if (keepAdvance) (bAdv - sAdv) / 2f else 0f
                    glyph = source.glyph(sgGid).transformed(srcScale, srcScale, dx, 0f)
                    advUnits = if (keepAdvance) bAdv else sAdv
                }
            }
            chars.add(Item(glyph, advUnits, false))
        }

        // 断行（只为放进画布宽度；高度靠整体缩放兜底）
        val rows = ArrayList<Row>()
        var cur = ArrayList<Item>()
        var curW = 0f
        fun flush() {
            if (cur.isNotEmpty()) {
                rows.add(Row(cur.toList()))
                cur = ArrayList()
                curW = 0f
            }
        }
        for (it in chars) {
            if (it.breakLine) { flush(); continue }
            val add = it.adv * k0
            if (curW + add > contentW && cur.isNotEmpty()) flush()
            if (rows.size >= 6) { flush(); break }
            cur.add(it)
            curW += add
        }
        flush()

        val emH0 = (base.ascent - base.descent) * k0
        val lineH0 = maxOf(emH0 + base.lineGap * k0, 1.35f * em0)

        val innerH = (boxH - vPad * 2f).coerceAtLeast(1f)
        val fit = (if (rows.isEmpty()) 1f else innerH / (lineH0 * rows.size)).coerceIn(0.05f, 1f)

        val k = k0 * fit
        val lineH = lineH0 * fit
        val boxDp = (boxH / density).dp

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(boxDp)
                .clip(RoundedCornerShape(12.dp))
                .background(background)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (rows.isEmpty()) return@Canvas
                val paint = Paint().apply {
                    isAntiAlias = true
                    color = contentColor.toArgb()
                    style = Paint.Style.FILL
                }
                val ascent = base.ascent * k
                val emH = (base.ascent - base.descent) * k
                val blockTop = (this.size.height - lineH * rows.size) / 2f

                rows.forEachIndexed { index, row ->
                    var w = 0f
                    for (i in row.items) w += i.adv * k
                    var x = (this.size.width - w) / 2f
                    val baseline = blockTop + index * lineH + (lineH - emH) / 2f + ascent
                    for (i in row.items) {
                        val g = i.glyph
                        if (g != null && !g.isEmpty) {
                            val p = android.graphics.Path()
                            GlyphPathBuilder.append(p, g, k, x, baseline)
                            drawIntoCanvas { c -> c.nativeCanvas.drawPath(p, paint) }
                        }
                        x += i.adv * k
                    }
                }
            }
        }
    }

    if (base.hasScalableOutlines.not()) {
        Text(
            text = "该字体是 CFF 轮廓，暂不支持预览",
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF9AA2AE),
            modifier = Modifier.padding(8.dp)
        )
    }
}

private class Item(val glyph: GlyphData?, val adv: Float, val breakLine: Boolean)

private class Row(val items: List<Item>)
