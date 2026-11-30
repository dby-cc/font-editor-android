package com.fe.fonteditor.ui

import android.graphics.Path
import com.fe.fonteditor.font.GlyphData
import com.fe.fonteditor.font.GlyphPoint

/**
 * 把字体轮廓（二次贝塞尔点集）转成 Android Path。
 *
 * 注意：字体坐标 Y 轴向上，Canvas Y 轴向下，所以 y 的缩放系数要取负，
 * 否则字形会上下颠倒。append(..., k, ox, oy) 已自动做翻转。
 */
object GlyphPathBuilder {

    fun append(out: Path, g: GlyphData, k: Float, ox: Float, oy: Float) {
        append(out, g, k, -k, ox, oy)
    }

    fun append(out: Path, g: GlyphData, kx: Float, ky: Float, ox: Float, oy: Float) {
        for (c in g.contours) appendContour(out, c, kx, ky, ox, oy)
    }

    private fun appendContour(
        out: Path,
        src: List<GlyphPoint>,
        kx: Float,
        ky: Float,
        ox: Float,
        oy: Float
    ) {
        val n = src.size
        if (n == 0) return
        val startIdx = src.indexOfFirst { it.onCurve }

        fun px(x: Float): Float = x * kx + ox
        fun py(y: Float): Float = y * ky + oy

        if (startIdx < 0) {
            val mx = (src[n - 1].x + src[0].x) / 2f
            val my = (src[n - 1].y + src[0].y) / 2f
            out.moveTo(px(mx), py(my))
            for (i in 0 until n) {
                val c = src[i]
                val nx = src[(i + 1) % n]
                val ex = if (i == n - 1) mx else (c.x + nx.x) / 2f
                val ey = if (i == n - 1) my else (c.y + nx.y) / 2f
                out.quadTo(px(c.x), py(c.y), px(ex), py(ey))
            }
            out.close()
            return
        }

        val s = src[startIdx]
        out.moveTo(px(s.x), py(s.y))

        var i = (startIdx + 1) % n
        var guard = 0
        while (guard <= n && i != startIdx) {
            val c = src[i]
            if (c.onCurve) {
                out.lineTo(px(c.x), py(c.y))
                i = (i + 1) % n
                guard++
            } else {
                val nx = src[(i + 1) % n]
                if (nx.onCurve) {
                    out.quadTo(px(c.x), py(c.y), px(nx.x), py(nx.y))
                    i = (i + 2) % n
                    guard += 2
                } else {
                    val mx = (c.x + nx.x) / 2f
                    val my = (c.y + nx.y) / 2f
                    out.quadTo(px(c.x), py(c.y), px(mx), py(my))
                    i = (i + 1) % n
                    guard++
                }
            }
        }
        out.close()
    }

    /** 以字形自身中心为基准做缩放（用于“变细”预览） */
    fun shrink(g: GlyphData, factor: Float): GlyphData {
        val b = g.bounds()
        val cx = (b[0] + b[2]) / 2f
        val cy = (b[1] + b[3]) / 2f
        return GlyphData(
            g.contours.map { c ->
                c.map { p ->
                    GlyphPoint(cx + (p.x - cx) * factor, cy + (p.y - cy) * factor, p.onCurve)
                }
            }
        )
    }
}
