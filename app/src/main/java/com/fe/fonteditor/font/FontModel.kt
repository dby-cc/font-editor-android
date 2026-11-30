package com.fe.fonteditor.font

import java.nio.charset.Charset

/** 一个轮廓点（二次贝塞尔控制点或曲线端点） */
class GlyphPoint(val x: Float, val y: Float, val onCurve: Boolean)

/** 一个已有字形的轮廓集合（每个 list 为一条闭合轮廓） */
class GlyphData(val contours: List<List<GlyphPoint>>) {
    val isEmpty: Boolean get() = contours.isEmpty()

    fun bounds(): FloatArray {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (c in contours) for (p in c) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        if (minX == Float.MAX_VALUE) return floatArrayOf(0f, 0f, 0f, 0f)
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    fun pointCount(): Int = contours.sumOf { it.size }

    fun transformed(scaleX: Float, scaleY: Float, dx: Float, dy: Float): GlyphData =
        GlyphData(contours.map { c -> c.map { p -> GlyphPoint(p.x * scaleX + dx, p.y * scaleY + dy, p.onCurve) } })
}

class NameRecord(
    val platformId: Int,
    val encodingId: Int,
    val languageId: Int,
    val nameId: Int,
    val value: String
)

/** 解析后的字体模型：度量、编码表、字形访问 */
class FontModel(val sfnt: SfntFont, private val cacheGlyphs: Boolean = true) {

    private val head: ByteArray? = sfnt.table("head")
    private val maxp: ByteArray? = sfnt.table("maxp")
    private val hhea: ByteArray? = sfnt.table("hhea")
    private val hmtx: ByteArray? = sfnt.table("hmtx")
    private val locaBytes: ByteArray? = sfnt.table("loca")
    val glyf: ByteArray? = sfnt.table("glyf")

    val cffOutlines: Boolean = SfntFont.isCffOutlines(sfnt)
    val hasOutlines: Boolean = glyf != null || cffOutlines

    /** OS/2 里的字重（usWeightClass）；缺失或非法时为 null */
    val os2WeightClass: Int?
        get() = sfnt.table("OS/2")?.let { o ->
            if (o.size >= 6) ByteIO.u16(o, 4) else null
        }?.takeIf { it in 1..1000 }

    /** OS/2 fsSelection 的 BOLD 位（偏移 62 的第 5 位） */
    val os2Bold: Boolean
        get() = sfnt.table("OS/2")?.let { o ->
            o.size >= 64 && (ByteIO.u16(o, 62) and 0x20) != 0
        } ?: false

    /** 从“子家族 / 完整名”里按常见命名推断字重 */
    val namedWeight: Int?
        get() {
            val s = (subFamily + " " + fullName).lowercase()
            val hits = listOf(
                "extrablack" to 950, "ultrablack" to 950, "black" to 900,
                "heavy" to 800, "extrabold" to 800, "ultrabold" to 800,
                "semibold" to 600, "demibold" to 600, "demi" to 600,
                "medium" to 500, "book" to 400, "regular" to 400, "normal" to 400,
                "extralight" to 200, "ultralight" to 200, "thin" to 100, "light" to 300,
                "bold" to 700
            )
            // 先匹配更靠前的长词，避免 "Bold" 抢了 "ExtraBold"
            return hits.firstOrNull { s.contains(it.first) }?.second
        }

    /** 综合判断后的字重：OS/2 优先，其次命名，再其次 fsSelection */
    val weightClass: Int
        get() = os2WeightClass ?: namedWeight ?: if (os2Bold) 700 else 400

    /** 这个字重是从哪读出来的，用于界面标注 */
    val weightSource: String
        get() = when {
            os2WeightClass != null -> "OS/2"
            namedWeight != null -> "命名推断"
            os2Bold -> "fsSelection"
            else -> "默认值"
        }

    val unitsPerEm: Int
    val numGlyphs: Int
    val locFormat: Int
    val numHMetrics: Int
    val ascent: Int
    val descent: Int
    val lineGap: Int

    private val loca: IntArray
    private val glyphCache = HashMap<Int, GlyphData>()
    val cmap: Map<Int, Int>
    private var namesCache: List<NameRecord>? = null

    init {
        if (head == null || head.size < 54) throw FontException("缺少 head 表，不是有效字体")
        if (maxp == null || maxp.size < 6) throw FontException("缺少 maxp 表，不是有效字体")
        unitsPerEm = ByteIO.u16(head, 18)
        locFormat = ByteIO.i16(head, 50)
        numGlyphs = ByteIO.u16(maxp, 4)

        val hh = hhea ?: throw FontException("缺少 hhea 表，不是有效字体")
        ascent = ByteIO.i16(hh, 4)
        descent = ByteIO.i16(hh, 6)
        lineGap = ByteIO.i16(hh, 8)
        numHMetrics = ByteIO.u16(hh, 34)

        if (numGlyphs > 65000) throw FontException("字形数量异常：$numGlyphs")

        loca = if (locaBytes != null && glyf != null) readLoca(locaBytes, numGlyphs, locFormat) else IntArray(numGlyphs + 1)
        cmap = readCmap(sfnt.table("cmap"))
    }

    val fontKind: String
        get() = if (cffOutlines) "OpenType（CFF 轮廓）" else if (glyf != null) "TrueType（glyf 轮廓）" else "未知"

    val hasScalableOutlines: Boolean get() = glyf != null

    // ---------- loca / hmtx ----------

    private fun readLoca(b: ByteArray, count: Int, format: Int): IntArray {
        val n = count + 1
        val arr = IntArray(n)
        if (format == 0) {
            for (i in 0 until n) {
                val idx = i * 2
                arr[i] = if (idx + 1 < b.size) ByteIO.u16(b, idx) * 2 else 0
            }
        } else {
            for (i in 0 until n) {
                val idx = i * 4
                arr[i] = if (idx + 3 < b.size) ByteIO.u32(b, idx).toInt() else 0
            }
        }
        return arr
    }

    fun glyphRaw(gid: Int): ByteArray {
        val g = glyf ?: return ByteArray(0)
        if (gid < 0 || gid >= numGlyphs) return ByteArray(0)
        val start = loca[gid]
        val end = loca[gid + 1]
        if (end <= start || start >= g.size) return ByteArray(0)
        return g.copyOfRange(start, minOf(end, g.size))
    }

    fun advance(gid: Int): Int {
        val h = hmtx ?: return unitsPerEm / 2
        if (gid < 0) return unitsPerEm / 2
        val idx = if (gid < numHMetrics) gid * 4 else (numHMetrics - 1) * 4
        if (idx + 1 >= h.size) return unitsPerEm / 2
        return ByteIO.u16(h, idx)
    }

    fun lsb(gid: Int): Int {
        val h = hmtx ?: return 0
        val idx = if (gid < numHMetrics) gid * 4 + 2 else (numHMetrics - 1) * 4 + 2
        if (idx + 1 >= h.size) return 0
        return ByteIO.i16(h, idx)
    }

    // ---------- 字形解码 ----------

    fun glyph(gid: Int, depth: Int = 0): GlyphData {
        if (glyf == null) return GlyphData(emptyList())
        if (cacheGlyphs && depth == 0) {
            glyphCache[gid]?.let { return it }
        }
        if (depth > 8 || gid < 0 || gid >= numGlyphs) return GlyphData(emptyList())
        val raw = glyphRaw(gid)
        if (raw.size < 10) {
            val empty = GlyphData(emptyList())
            if (cacheGlyphs && depth == 0) glyphCache[gid] = empty
            return empty
        }
        val nc = ByteIO.i16(raw, 0)
        val result = if (nc >= 0) GlyphCodec.decodeSimple(raw) else decodeComposite(raw, depth)
        if (cacheGlyphs && depth == 0) glyphCache[gid] = result
        return result
    }

    private fun decodeComposite(b: ByteArray, depth: Int): GlyphData {
        var p = 10
        val contours = ArrayList<List<GlyphPoint>>()
        var more = true
        var guard = 0
        while (more && p + 4 <= b.size && guard++ < 64) {
            val flags = ByteIO.u16(b, p)
            val gid = ByteIO.u16(b, p + 2)
            p += 4
            var dx = 0
            var dy = 0
            if (flags and 0x0001 != 0) {
                if (flags and 0x0002 != 0) {
                    if (p + 4 > b.size) break
                    dx = ByteIO.i16(b, p)
                    dy = ByteIO.i16(b, p + 2)
                    p += 4
                } else {
                    if (p + 2 > b.size) break
                    dx = ByteIO.i8(b, p)
                    dy = ByteIO.i8(b, p + 1)
                    p += 2
                }
            } else {
                p += if (flags and 0x0002 != 0) 4 else 2
            }
            var a = 1f
            var bb = 0f
            var c = 0f
            var d = 1f
            if (flags and 0x0008 != 0) {
                if (p + 2 > b.size) break
                a = ByteIO.i16(b, p) / 16384f
                d = a
                p += 2
            } else if (flags and 0x0040 != 0) {
                if (p + 4 > b.size) break
                a = ByteIO.i16(b, p) / 16384f
                d = ByteIO.i16(b, p + 2) / 16384f
                p += 4
            } else if (flags and 0x0080 != 0) {
                if (p + 8 > b.size) break
                a = ByteIO.i16(b, p) / 16384f
                bb = ByteIO.i16(b, p + 2) / 16384f
                c = ByteIO.i16(b, p + 4) / 16384f
                d = ByteIO.i16(b, p + 6) / 16384f
                p += 8
            }
            val comp = glyph(gid, depth + 1)
            for (ct in comp.contours) {
                contours.add(ct.map { pt ->
                    GlyphPoint(a * pt.x + c * pt.y + dx, bb * pt.x + d * pt.y + dy, pt.onCurve)
                })
            }
            more = flags and 0x0020 != 0
        }
        return GlyphData(contours)
    }

    // ---------- cmap ----------

    private fun readCmap(c: ByteArray?): Map<Int, Int> {
        if (c == null || c.size < 4) return emptyMap()
        val n = ByteIO.u16(c, 2)
        var best: Pair<Int, Int>? = null // subtable offset to score
        var bestScore = -1
        for (i in 0 until n) {
            val rec = 4 + i * 8
            if (rec + 8 > c.size) break
            val pid = ByteIO.u16(c, rec)
            val eid = ByteIO.u16(c, rec + 2)
            val off = ByteIO.u32(c, rec + 4).toInt()
            if (off < 0 || off + 2 > c.size) continue
            val fmt = ByteIO.u16(c, off)
            var score = when (fmt) {
                12 -> 100
                4 -> 60
                6 -> 30
                0 -> 10
                else -> -1
            }
            if (pid == 3 && eid == 10) score += 10
            else if (pid == 3 && eid == 1) score += 5
            else if (pid == 0) score += 3
            if (score > bestScore) {
                bestScore = score
                best = off to fmt
            }
        }
        if (best == null) return emptyMap()
        val (off, fmt) = best
        return when (fmt) {
            12 -> readCmap12(c, off)
            4 -> readCmap4(c, off)
            6 -> readCmap6(c, off)
            0 -> readCmap0(c, off)
            else -> emptyMap()
        }
    }

    private fun readCmap0(c: ByteArray, off: Int): Map<Int, Int> {
        val map = HashMap<Int, Int>()
        for (i in 0 until 256) {
            val idx = off + 6 + i
            if (idx >= c.size) break
            val g = ByteIO.u8(c, idx)
            if (g != 0) map[i] = g
        }
        return map
    }

    private fun readCmap6(c: ByteArray, off: Int): Map<Int, Int> {
        val map = HashMap<Int, Int>()
        val first = ByteIO.u16(c, off + 6)
        val count = ByteIO.u16(c, off + 8)
        for (i in 0 until count) {
            val idx = off + 10 + i * 2
            if (idx + 1 >= c.size) break
            val g = ByteIO.u16(c, idx)
            if (g != 0) map[first + i] = g
        }
        return map
    }

    private fun readCmap4(c: ByteArray, off: Int): Map<Int, Int> {
        val map = HashMap<Int, Int>()
        val segCountX2 = ByteIO.u16(c, off + 6)
        val segCount = segCountX2 / 2
        if (segCount <= 0) return map
        val endBase = off + 14
        val startBase = endBase + segCountX2 + 2
        val deltaBase = startBase + segCountX2
        val rangeBase = deltaBase + segCountX2
        for (s in 0 until segCount) {
            val end = ByteIO.u16(c, endBase + s * 2)
            val start = ByteIO.u16(c, startBase + s * 2)
            val delta = ByteIO.i16(c, deltaBase + s * 2)
            val rangeOff = ByteIO.u16(c, rangeBase + s * 2)
            if (start > end || start == 0xFFFF) continue
            for (cp in start..end) {
                var g: Int
                if (rangeOff == 0) {
                    g = (cp + delta) and 0xFFFF
                } else {
                    val idx = rangeBase + s * 2 + rangeOff + (cp - start) * 2
                    if (idx + 1 >= c.size) continue
                    val raw = ByteIO.u16(c, idx)
                    g = if (raw == 0) 0 else (raw + delta) and 0xFFFF
                }
                if (g != 0) map[cp] = g
            }
        }
        return map
    }

    private fun readCmap12(c: ByteArray, off: Int): Map<Int, Int> {
        val map = HashMap<Int, Int>()
        val nGroups = ByteIO.u32(c, off + 12).toInt()
        if (nGroups <= 0 || nGroups > 200000) return map
        for (i in 0 until nGroups) {
            val rec = off + 16 + i * 12
            if (rec + 12 > c.size) break
            val start = ByteIO.u32(c, rec).toInt()
            val end = ByteIO.u32(c, rec + 4).toInt()
            val gid = ByteIO.u32(c, rec + 8).toInt()
            if (start > end) continue
            val span = end - start + 1
            if (span > 200000) continue
            for (k in 0 until span) {
                map[start + k] = gid + k
            }
        }
        return map
    }

    // ---------- name 表 ----------

    fun names(): List<NameRecord> {
        namesCache?.let { return it }
        val t = sfnt.table("name") ?: return emptyList<NameRecord>().also { namesCache = it }
        val out = ArrayList<NameRecord>()
        if (t.size < 6) return out.also { namesCache = it }
        val count = ByteIO.u16(t, 2)
        val strOff = ByteIO.u16(t, 4)
        for (i in 0 until count) {
            val rec = 6 + i * 12
            if (rec + 12 > t.size) break
            val pid = ByteIO.u16(t, rec)
            val eid = ByteIO.u16(t, rec + 2)
            val lid = ByteIO.u16(t, rec + 4)
            val nid = ByteIO.u16(t, rec + 6)
            val len = ByteIO.u16(t, rec + 8)
            val off = ByteIO.u16(t, rec + 10)
            val start = strOff + off
            if (start + len > t.size || len <= 0) continue
            val bytes = t.copyOfRange(start, start + len)
            val value = try {
                if (pid == 3 || pid == 0) String(bytes, Charset.forName("UTF-16BE"))
                else String(bytes, Charset.forName("ISO-8859-1"))
            } catch (e: Exception) {
                ""
            }
            out.add(NameRecord(pid, eid, lid, nid, value.replace("\u0000", "")))
        }
        namesCache = out
        return out
    }

    fun name(nameId: Int): String =
        names().firstOrNull { it.nameId == nameId }?.value?.trim().orEmpty()

    val familyName: String get() = name(1).ifBlank { "未命名字体" }
    val subFamily: String get() = name(2).ifBlank { "Regular" }
    val fullName: String get() = name(4).ifBlank { familyName }
    val versionString: String get() = name(5)
    val uniqueId: String get() = name(3)
    val copyright: String get() = name(0)

    /** 可预览的字符（有 cmap 映射的码位），按码位升序 */
    fun codePointList(): List<Int> = cmap.keys.sorted()

    fun gidOf(cp: Int): Int = cmap[cp] ?: 0

    /**
     * 单个字形的左右留白合计（hmtx 的 advance − 墨迹宽），单位 font units。
     * 这就是字体“自带字距”的来源：步进比字形本身宽多少。
     */
    fun sideGap(gid: Int): Float {
        if (gid <= 0) return 0f
        val g = glyph(gid)
        if (g.isEmpty) return 0f
        val b = g.bounds()
        val ink = b[2] - b[0]
        if (ink <= 0f) return 0f
        return advance(gid) - ink
    }

    /** 某批码位的平均字距，单位「千分之一 em」（与预览/导出的字距同一口径） */
    fun averageSpacing(cps: Iterable<Int>, limit: Int = 200): Float {
        val upm = unitsPerEm.toFloat().coerceAtLeast(1f)
        var sum = 0f
        var n = 0
        for (cp in cps) {
            if (n >= limit) break
            val gid = gidOf(cp)
            if (gid == 0) continue
            val gap = sideGap(gid)
            if (gap <= 0f) continue
            sum += gap
            n++
        }
        return if (n == 0) 0f else (sum / n) / upm * 1000f
    }

    /** 原字体自带字距：汉字 / 数字 / 字母 三类分别平均，单位 ‰ em */
    val spacingCjk: Float by lazy { averageSpacing(codePointList().filter { it in 0x4E00..0x9FFF }) }
    val spacingDigits: Float by lazy { averageSpacing((0x30..0x39).toList()) }
    val spacingLatin: Float by lazy {
        averageSpacing((('a'..'z') + ('A'..'Z')).map { it.code })
    }
}
