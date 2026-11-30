package com.fe.fonteditor.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import com.fe.fonteditor.font.FontModel

/** 预览画布固定高度，与网页 .preview-canvas-wrap 的 118px 一致 */
private const val PREVIEW_BOX_DP = 118f

/**
 * 字体预览：按 glyf 轮廓自己绘制，不依赖系统字体，所以“粗细”完全由自己控制。
 *
 * 字号口径（关键）：**直接按屏幕物理像素画**，不做密度/字号缩放换算。
 * 这样滑杆上的 70 约等于手机上正常正文的大小，档位调整时是“相对变化”，
 * 跟你平时看手机文字的感觉一致（这是 1.9.2 版用户认可的口径）。
 *
 * 版式照网页：画布固定 118dp 高，内容垂直居中；只有输入换行符才换行，
 * 一行比屏幕宽就横向滚动（网页是 canvas 变宽 + overflow:auto），绝不为了塞进框而偷偷缩字。
 *
 *  - 字距单位「千分之一 em」，预览与导出同一个数
 *  - 加粗描边宽 = (粗细 − 原字重) × 字号像素 / 10000，向外扩一半，
 *    正好等于导出写进轮廓的偏移量 (粗细−原字重)×字号像素/20000
 *  - 变细用同量底色向内侵蚀（网页是离屏侵蚀，同一口径）
 */
@Composable
fun FontPreview(
    model: FontModel,
    text: String,
    sizePx: Float,
    weight: Float,
    spacingPx: Float,
    baseWeight: Float = 400f,
    modifier: Modifier = Modifier,
    background: Color = Color(0xFFF7F8FA),
    contentColor: Color = Color(0xFF000000)
) {
    val metrics = LocalDensity.current
    val density = metrics.density
    val fontScale = metrics.fontScale
    val upm = model.unitsPerEm.toFloat().coerceAtLeast(1f)
    val scroll = rememberScrollState()

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availW = constraints.maxWidth.toFloat()
        val hPad = 14f * density
        val boxH = PREVIEW_BOX_DP * density

        // 字号按屏幕物理像素直接画（1.9.2 的口径）：70 ≈ 手机上正文的大小，
        // 不再乘屏幕密度，避免同一档位在不同机器上长得完全不一样。
        val em = sizePx
        val k = em / upm
        val gap = spacingPx * em / 1000f

        val lines = buildLines(model, text)
        val lineW = (lines.maxOfOrNull { lineWidth(it, k, gap) } ?: 0f) + hPad * 2f
        val contentPx = maxOf(availW, lineW)

        val boxDp = PREVIEW_BOX_DP.dp
        val contentDp = (contentPx / density).dp

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(boxDp)
                .clip(RoundedCornerShape(12.dp))
                .background(background)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(scroll)
            ) {
                Canvas(modifier = Modifier.width(contentDp).height(boxDp)) {
                    if (lines.isEmpty()) return@Canvas
                    val strokeW = (weight - baseWeight) * em / 10000f
                    val fill = Paint().apply {
                        isAntiAlias = true
                        color = contentColor.toArgb()
                        style = Paint.Style.FILL
                    }
                    val ink = Paint().apply {
                        isAntiAlias = true
                        color = contentColor.toArgb()
                    }
                    if (strokeW > 0f) {
                        ink.style = Paint.Style.FILL_AND_STROKE
                        ink.strokeWidth = strokeW
                    }
                    val erode = Paint().apply {
                        isAntiAlias = true
                        color = background.toArgb()
                        style = Paint.Style.STROKE
                        strokeWidth = -strokeW
                    }

                    val ascent = model.ascent * k
                    val emH = (model.ascent - model.descent) * k
                    val lineH = (model.ascent - model.descent + model.lineGap) * k
                    val blockTop = (this.size.height - lineH * lines.size) / 2f

                    lines.forEachIndexed { index, line ->
                        val w = lineWidth(line, k, gap)
                        val baseline = blockTop + index * lineH + (lineH - emH) / 2f + ascent
                        // 装得下就居中，装不下就左对齐（多出的靠横向滑动看）
                        var x = if (contentPx <= availW + 0.5f && lines.size > 0) {
                            hPad + (availW - hPad * 2f - w) / 2f
                        } else {
                            hPad
                        }
                        for (item in line.chars) {
                            val g = model.glyph(item.gid)
                            if (!g.isEmpty) {
                                val p = android.graphics.Path()
                                GlyphPathBuilder.append(p, g, k, x, baseline)
                                if (strokeW >= 0f) {
                                    drawIntoCanvas { c -> c.nativeCanvas.drawPath(p, ink) }
                                } else {
                                    drawIntoCanvas { c -> c.nativeCanvas.drawPath(p, fill) }
                                    drawIntoCanvas { c -> c.nativeCanvas.drawPath(p, erode) }
                                }
                            }
                            x += item.adv * k + gap
                        }
                    }
                }
            }
        }
    }

    if (model.hasScalableOutlines.not()) {
        Text(
            text = "该字体是 CFF 轮廓，暂不支持预览",
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF9AA2AE),
            modifier = Modifier.padding(10.dp)
        )
    }
}

private class PrevChar(val gid: Int, val adv: Float)

private class PrevLine(val chars: List<PrevChar>)

private fun lineWidth(line: PrevLine, k: Float, gap: Float): Float {
    if (line.chars.isEmpty()) return 0f
    var w = 0f
    for (c in line.chars) w += c.adv * k
    w += gap * (line.chars.size - 1)
    return w
}

/** 只按输入里的换行符分行（网页同样不自动折行）；缺字（gid=0）跳过 */
private fun buildLines(model: FontModel, text: String): List<PrevLine> {
    val out = ArrayList<PrevLine>()
    var cur = ArrayList<PrevChar>()
    fun flush() {
        if (cur.isNotEmpty()) out.add(PrevLine(cur.toList()))
        cur = ArrayList()
    }
    for (ch in text) {
        when (ch) {
            '\n' -> flush()
            '\r' -> {}
            else -> {
                val gid = model.gidOf(ch.code)
                if (gid != 0) cur.add(PrevChar(gid, model.advance(gid).toFloat()))
            }
        }
        if (out.size >= 8) break
    }
    flush()
    return out
}
