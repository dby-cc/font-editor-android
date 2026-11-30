package com.fe.fonteditor.font

import java.io.ByteArrayOutputStream

/** 字形轮廓的二进制编解码（TrueType 简单字形 ↔ 点集） */
object GlyphCodec {

    fun decodeSimple(b: ByteArray, start: Int = 0): GlyphData {
        if (start + 10 > b.size) return GlyphData(emptyList())
        val nc = ByteIO.i16(b, start)
        if (nc <= 0 || nc > 1000) return GlyphData(emptyList())
        val endPts = IntArray(nc) { ByteIO.u16(b, start + 10 + it * 2) }
        var p = start + 10 + nc * 2
        if (p + 2 > b.size) return GlyphData(emptyList())
        val instrLen = ByteIO.u16(b, p)
        p += 2 + instrLen
        if (p > b.size) return GlyphData(emptyList())
        val nPoints = endPts[nc - 1] + 1
        if (nPoints <= 0 || nPoints > 20000) return GlyphData(emptyList())

        val flags = ByteArray(nPoints)
        var i = 0
        while (i < nPoints) {
            if (p >= b.size) break
            val f = ByteIO.u8(b, p)
            p++
            flags[i] = f.toByte()
            i++
            if (f and 0x08 != 0) {
                if (p >= b.size) break
                val rep = ByteIO.u8(b, p)
                p++
                var r = 0
                while (r < rep && i < nPoints) {
                    flags[i] = f.toByte()
                    i++
                    r++
                }
            }
        }

        val xs = IntArray(nPoints)
        var x = 0
        for (k in 0 until nPoints) {
            val f = flags[k].toInt() and 0xFF
            when {
                f and 0x02 != 0 -> {
                    if (p >= b.size) break
                    val d = ByteIO.u8(b, p)
                    p++
                    x += if (f and 0x10 != 0) d else -d
                }
                f and 0x10 == 0 -> {
                    if (p + 2 > b.size) break
                    x += ByteIO.i16(b, p)
                    p += 2
                }
            }
            xs[k] = x
        }

        val ys = IntArray(nPoints)
        var y = 0
        for (k in 0 until nPoints) {
            val f = flags[k].toInt() and 0xFF
            when {
                f and 0x04 != 0 -> {
                    if (p >= b.size) break
                    val d = ByteIO.u8(b, p)
                    p++
                    y += if (f and 0x20 != 0) d else -d
                }
                f and 0x20 == 0 -> {
                    if (p + 2 > b.size) break
                    y += ByteIO.i16(b, p)
                    p += 2
                }
            }
            ys[k] = y
        }

        val contours = ArrayList<List<GlyphPoint>>(nc)
        var s = 0
        for (e in endPts) {
            if (e >= nPoints) break
            val pts = ArrayList<GlyphPoint>(e - s + 1)
            for (k in s..e) {
                pts.add(GlyphPoint(xs[k].toFloat(), ys[k].toFloat(), (flags[k].toInt() and 0x01) != 0))
            }
            if (pts.isNotEmpty()) contours.add(pts)
            s = e + 1
        }
        return GlyphData(contours)
    }

    /** 编码为 TrueType 简单字形（不写指令，坐标用 2 字节增量） */
    fun encode(g: GlyphData): ByteArray {
        val contours = g.contours.filter { it.isNotEmpty() }
        if (contours.isEmpty()) return ByteArray(0)
        val nPts = contours.sumOf { it.size }
        if (nPts > 20000 || contours.size > 1000) return ByteArray(0)

        val bbox = g.bounds()
        val nC = contours.size
        val size = 10 + nC * 2 + 2 + nPts + nPts * 4
        val out = ByteArray(size)

        ByteIO.putU16(out, 0, nC)
        ByteIO.putU16(out, 2, clampI16(bbox[0]).toInt())
        ByteIO.putU16(out, 4, clampI16(bbox[1]).toInt())
        ByteIO.putU16(out, 6, clampI16(bbox[2]).toInt())
        ByteIO.putU16(out, 8, clampI16(bbox[3]).toInt())

        var idx = 0
        val endPts = IntArray(nC)
        for (c in contours.indices) {
            idx += contours[c].size
            endPts[c] = idx - 1
            ByteIO.putU16(out, 10 + c * 2, endPts[c])
        }

        var p = 10 + nC * 2
        ByteIO.putU16(out, p, 0) // instructionLength
        p += 2

        // flags
        val flat = ArrayList<GlyphPoint>(nPts)
        for (c in contours) flat.addAll(c)
        for (k in 0 until nPts) {
            out[p + k] = if (flat[k].onCurve) 0x01 else 0x00
        }
        p += nPts

        // x 增量
        var prev = 0
        for (k in 0 until nPts) {
            val x = clampI16(flat[k].x).toInt()
            ByteIO.putU16(out, p, x - prev)
            prev = x
            p += 2
        }
        // y 增量
        prev = 0
        for (k in 0 until nPts) {
            val y = clampI16(flat[k].y).toInt()
            ByteIO.putU16(out, p, y - prev)
            prev = y
            p += 2
        }
        return out
    }

    /** 与 [encode] 完全一致的字节数预估（用于一次性分配精确大小的缓冲） */
    fun encodedSize(g: GlyphData): Int {
        val contours = g.contours.filter { it.isNotEmpty() }
        if (contours.isEmpty()) return 0
        val nPts = contours.sumOf { it.size }
        if (nPts > 20000 || contours.size > 1000) return 0
        return 10 + contours.size * 2 + 2 + nPts * 5
    }

    private fun clampI16(v: Float): Short {
        val i = Math.round(v)
        return when {
            i > 32767 -> 32767
            i < -32768 -> -32768
            else -> i.toShort()
        }
    }

    /** 拼装 glyf + loca（长格式） */
    fun buildGlyf(glyphs: List<ByteArray>): Pair<ByteArray, ByteArray> {
        val glyf = ByteArrayOutputStream()
        val loca = IntArray(glyphs.size + 1)
        for (i in glyphs.indices) {
            loca[i] = glyf.size()
            val data = glyphs[i]
            glyf.write(data)
            // 4 字节对齐，便于后续工具处理
            val pad = (4 - (data.size % 4)) % 4
            if (pad > 0) glyf.write(ByteArray(pad))
        }
        loca[glyphs.size] = glyf.size()

        val locaBytes = ByteArray((glyphs.size + 1) * 4)
        for (i in loca.indices) {
            ByteIO.putU32(locaBytes, i * 4, loca[i].toLong())
        }
        return glyf.toByteArray() to locaBytes
    }
}
