package com.fe.fonteditor.font

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 把「字号 / 粗细」烘焙进字体轮廓。
 *
 * 粗细用的是**轮廓外扩/内缩（offset）**，不是复制轮廓：
 * 点数完全不变，只改坐标，所以文件体积几乎不涨（网页版也是这么做的）。
 *  - 外轮廓沿“远离字形内部”的法线方向移动
 *  - 孔洞（内轮廓）反向移动，孔洞变小 → 笔画变粗
 *  - 粗细 < 400 时 delta 取负，外轮廓内移、孔洞放大 → 笔画变细
 *
 * 内存处理：
 *  - 不缓存字形（两万多 CJK 字形缓存下来会直接吃满堆）
 *  - glyf 先算精确总长再一次性分配，逐个写入
 *  - 重打包时 table 不整份复制
 */
object FontBaker {

    const val NEUTRAL_SIZE = 70f
    const val NEUTRAL_WEIGHT = 400

    fun isNeutral(sizePx: Float, weight: Int, baseWeight: Int = NEUTRAL_WEIGHT): Boolean =
        abs(sizePx - NEUTRAL_SIZE) < 0.5f && weight == baseWeight

    fun isPlain(
        sizePx: Float,
        weight: Int,
        spacingPx: Float,
        baseWeight: Int = NEUTRAL_WEIGHT
    ): Boolean = isNeutral(sizePx, weight, baseWeight) && abs(spacingPx) < 0.05f

    fun bake(
        bytes: ByteArray,
        sizePx: Float,
        weight: Int,
        spacingPx: Float = 0f,
        baseWeight: Int = NEUTRAL_WEIGHT
    ): ByteArray {
        val sfnt = SfntFont.parse(bytes)
        val model = FontModel(sfnt, cacheGlyphs = false)
        if (model.glyf == null) throw FontException("该字体是 CFF 轮廓，烘焙大小/粗细暂不支持")

        val upm = model.unitsPerEm.toFloat().coerceAtLeast(1f)
        val sizeScale = (sizePx / NEUTRAL_SIZE).coerceIn(0.15f, 6f)
        val w = weight.coerceIn(100, 900)
        // 轮廓外扩量：相对这台字体自带的字重（不是固定 400）计算，
        // 原字体是 480 就落在 480；系数与网页版一致，(粗细-原字重)/20000 em，
        // 拉满 ±500 大约 ±2.5% em，和预览里的描边宽度是同一套数
        val delta = (w - baseWeight.coerceIn(100, 900)) * upm / 20000f
        // 字距按「千分之一 em」写进 advance，和预览共用一个口径
        val spacingUnits = spacingPx * upm / 1000f
        val s = sizeScale

        val n = model.numGlyphs
        val advances = IntArray(n)
        val lsbs = IntArray(n)
        val xMaxs = IntArray(n)
        val sizes = IntArray(n)

        // 第一遍：只算每个字形编码后的精确字节数
        var total = 0
        for (gid in 0 until n) {
            val g = transformed(model.glyph(gid), s, delta)
            val bytes = GlyphCodec.encodedSize(g)
            sizes[gid] = bytes
            total += pad4(bytes)
            advances[gid] = ((model.advance(gid) * s) + 2f * delta + spacingUnits)
                .roundToInt().coerceIn(0, 65535)
        }

        // 第二遍：按精确长度分配，逐个写入
        val glyf = ByteArray(total)
        val locaBytes = ByteArray((n + 1) * 4)
        var cursor = 0
        var maxPts = 0
        var maxContours = 0
        var globalXMin = Int.MAX_VALUE
        var globalYMin = Int.MAX_VALUE
        var globalXMax = Int.MIN_VALUE
        var globalYMax = Int.MIN_VALUE
        var maxAdv = 0

        for (gid in 0 until n) {
            ByteIO.putU32(locaBytes, gid * 4, cursor.toLong())
            if (advances[gid] > maxAdv) maxAdv = advances[gid]
            if (sizes[gid] <= 0) continue

            val g = transformed(model.glyph(gid), s, delta)
            val enc = GlyphCodec.encode(g)
            if (enc.isEmpty()) continue
            System.arraycopy(enc, 0, glyf, cursor, enc.size)
            cursor += pad4(enc.size)

            val b = g.bounds()
            lsbs[gid] = Math.round(b[0])
            xMaxs[gid] = Math.round(b[2])
            if (b[0] < globalXMin) globalXMin = Math.round(b[0])
            if (b[1] < globalYMin) globalYMin = Math.round(b[1])
            if (b[2] > globalXMax) globalXMax = Math.round(b[2])
            if (b[3] > globalYMax) globalYMax = Math.round(b[3])
            if (g.contours.size > maxContours) maxContours = g.contours.size
            val pts = g.pointCount()
            if (pts > maxPts) maxPts = pts
        }
        ByteIO.putU32(locaBytes, n * 4, total.toLong())
        if (globalXMin == Int.MAX_VALUE) {
            globalXMin = 0; globalYMin = 0; globalXMax = 0; globalYMax = 0
        }

        val tables = HashMap<String, ByteArray>()
        for ((k, v) in sfnt.tables) tables[k] = v
        tables["glyf"] = glyf
        tables["loca"] = locaBytes
        tables.remove("hdmx")
        tables.remove("VDMX")
        tables.remove("LTSH")
        tables.remove("DSIG")
        tables.remove("CFF ")
        tables.remove("CFF2")

        tables["head"]?.let { h ->
            if (h.size >= 54) {
                ByteIO.putU16(h, 36, globalXMin and 0xFFFF)
                ByteIO.putU16(h, 38, globalYMin and 0xFFFF)
                ByteIO.putU16(h, 40, globalXMax and 0xFFFF)
                ByteIO.putU16(h, 42, globalYMax and 0xFFFF)
                // macStyle：粗体位（bit0），让系统的“粗体”标记也对得上
                val mac = ByteIO.u16(h, 44)
                ByteIO.putU16(h, 44, if (w >= 600) mac or 0x01 else mac and 0x01.inv())
                ByteIO.putU16(h, 50, 1)
            }
        }

        tables["hhea"]?.let { h ->
            if (h.size >= 36) {
                var minLsb = Short.MAX_VALUE.toInt()
                var minRsb = Short.MAX_VALUE.toInt()
                var maxExtent = Short.MIN_VALUE.toInt()
                for (gid in 0 until n) {
                    val lsb = lsbs[gid]
                    val xMax = xMaxs[gid]
                    val rsb = advances[gid] - xMax
                    if (lsb < minLsb) minLsb = lsb
                    if (rsb < minRsb) minRsb = rsb
                    if (xMax > maxExtent) maxExtent = xMax
                }
                if (minLsb == Short.MAX_VALUE.toInt()) minLsb = 0
                if (minRsb == Short.MAX_VALUE.toInt()) minRsb = 0
                if (maxExtent == Short.MIN_VALUE.toInt()) maxExtent = 0
                ByteIO.putU16(h, 10, maxAdv)
                ByteIO.putU16(h, 12, minLsb and 0xFFFF)
                ByteIO.putU16(h, 14, minRsb and 0xFFFF)
                ByteIO.putU16(h, 16, maxExtent and 0xFFFF)
                ByteIO.putU16(h, 34, n)
            }
        }

        val hmtx = ByteArray(n * 4)
        for (gid in 0 until n) {
            ByteIO.putU16(hmtx, gid * 4, advances[gid])
            ByteIO.putU16(hmtx, gid * 4 + 2, lsbs[gid] and 0xFFFF)
        }
        tables["hmtx"] = hmtx

        tables["maxp"]?.let { m ->
            if (m.size >= 6) {
                ByteIO.putU16(m, 4, n)
                if (m.size >= 32) {
                    ByteIO.putU16(m, 6, min(maxPts, 0xFFFF))
                    ByteIO.putU16(m, 8, min(maxContours, 0xFFFF))
                    ByteIO.putU16(m, 10, 0)
                    ByteIO.putU16(m, 12, 0)
                    ByteIO.putU16(m, 14, 2)
                    ByteIO.putU16(m, 26, 0)
                    ByteIO.putU16(m, 28, 0)
                    ByteIO.putU16(m, 30, 0)
                }
            }
        }

        tables["OS/2"]?.let { o ->
            if (o.size >= 6) ByteIO.putU16(o, 4, w)
            if (o.size >= 64) {
                val sel = ByteIO.u16(o, 62)
                ByteIO.putU16(o, 62, if (w >= 600) sel or 0x20 else sel and 0x20.inv())
            }
        } ?: run {
            // 有些安卓字体（尤其是从 mtz/hwt 里扒出来的）没有 OS/2，
            // 不补一张的话，重新导入时读不到字重，会显示成默认 400
            tables["OS/2"] = buildMinimalOs2(model, w)
        }

        sfnt.tables.remove("glyf")
        sfnt.tables.remove("loca")

        val version = if (sfnt.version == SfntFont.VER_OTTO) SfntFont.VER_TRUETYPE else sfnt.version
        return SfntWriter.build(version, tables, copyTables = false)
    }

    /** 给缺 OS/2 的字体补一张最小可用的 v4 表，保证字重能被读出来 */
    private fun buildMinimalOs2(model: FontModel, w: Int): ByteArray {
        val b = ByteArray(96)
        val upm = model.unitsPerEm.coerceAtLeast(1)
        ByteIO.putU16(b, 0, 4)                 // version
        ByteIO.putU16(b, 2, 500)               // xAvgCharWidth
        ByteIO.putU16(b, 4, w.coerceIn(100, 900)) // usWeightClass
        ByteIO.putU16(b, 6, 5)                 // usWidthClass = Medium
        ByteIO.putU16(b, 8, 0)                 // fsType = 可自由嵌入
        ByteIO.putU16(b, 26, (upm / 20).coerceIn(1, 0xFFFF)) // yStrikeoutSize
        ByteIO.putU16(b, 28, (upm / 3).coerceIn(0, 0xFFFF))   // yStrikeoutPosition
        ByteIO.putU16(b, 62, if (w >= 600) 0x20 else 0x40)    // fsSelection: BOLD / REGULAR
        ByteIO.putU16(b, 64, 0x20)             // usFirstCharIndex
        ByteIO.putU16(b, 66, 0xFFFF)           // usLastCharIndex
        ByteIO.putU16(b, 68, model.ascent and 0xFFFF)
        ByteIO.putU16(b, 70, model.descent and 0xFFFF)
        ByteIO.putU16(b, 72, 0)
        ByteIO.putU16(b, 74, maxOf(model.ascent, 0) and 0xFFFF)
        ByteIO.putU16(b, 76, maxOf(-model.descent, 0) and 0xFFFF)
        ByteIO.putU32(b, 78, 0x00000001L)      // Latin 1
        ByteIO.putU16(b, 90, 0)
        ByteIO.putU16(b, 92, 0x20)
        return b
    }

    /** 缩放 + 轮廓外扩（delta 可正可负），点数保持不变 */
    private fun transformed(gd: GlyphData, s: Float, delta: Float): GlyphData {
        if (gd.contours.isEmpty()) return gd
        val scaled = gd.contours.map { c -> c.map { p -> GlyphPoint(p.x * s, p.y * s, p.onCurve) } }
        if (abs(delta) < 0.05f) return GlyphData(scaled)
        return GlyphData(offsetContours(scaled, delta))
    }

    /**
     * 沿法线做轮廓偏移。
     * 外轮廓朝“远离内部”方向，孔洞朝孔内方向（即两种轮廓同向加粗的效果）。
     */
    private fun offsetContours(contours: List<List<GlyphPoint>>, delta: Float): List<List<GlyphPoint>> {
        return contours.mapIndexed { idx, c ->
            val nPts = c.size
            if (nPts < 3) return@mapIndexed c

            // 代表点是否落在别的轮廓里 → 说明这是孔洞
            val rep = c.firstOrNull { it.onCurve } ?: c[0]
            var isHole = false
            for (k in contours.indices) {
                if (k == idx) continue
                val other = contours[k]
                if (other.size >= 3 && insidePolygon(rep.x, rep.y, other)) {
                    isHole = true
                    break
                }
            }

            val area = signedArea(c)
            // area > 0：逆时针，内部在左；area < 0：顺时针，内部在右
            val dir = if (isHole) 1f else -1f
            val out = ArrayList<GlyphPoint>(nPts)
            for (i in 0 until nPts) {
                val prev = c[(i - 1 + nPts) % nPts]
                val next = c[(i + 1) % nPts]
                var tx = next.x - prev.x
                var ty = next.y - prev.y
                val len = sqrt(tx * tx + ty * ty)
                if (len < 1e-6f) {
                    out.add(c[i])
                    continue
                }
                tx /= len
                ty /= len
                val inx = if (area >= 0f) -ty else ty
                val iny = if (area >= 0f) tx else -tx
                out.add(
                    GlyphPoint(
                        c[i].x + inx * delta * dir,
                        c[i].y + iny * delta * dir,
                        c[i].onCurve
                    )
                )
            }
            out
        }
    }

    private fun signedArea(c: List<GlyphPoint>): Float {
        var a = 0.0
        for (i in c.indices) {
            val p = c[i]
            val q = c[(i + 1) % c.size]
            a += p.x.toDouble() * q.y - q.x.toDouble() * p.y
        }
        return (a / 2.0).toFloat()
    }

    private fun insidePolygon(px: Float, py: Float, poly: List<GlyphPoint>): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val xi = poly[i].x
            val yi = poly[i].y
            val xj = poly[j].x
            val yj = poly[j].y
            if ((yi > py) != (yj > py)) {
                val xCross = (xj - xi) * (py - yi) / ((yj - yi).takeIf { abs(it) > 1e-9f } ?: 1e-9f) + xi
                if (px < xCross) inside = !inside
            }
            j = i
        }
        return inside
    }

    private fun pad4(n: Int): Int = (n + 3) and 0xFFFFFFFC.toInt()
}
