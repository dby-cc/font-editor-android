package com.fe.fonteditor.font

import java.io.ByteArrayOutputStream

/**
 * cmap 表生成器：合并字体时必须重写 cmap（原有代码只换同码位字形，从没动过 cmap）。
 *
 * 输出：
 *  - platform 3 / encoding 10 → format 12（覆盖全部码位，分组压缩，最可靠）
 *  - platform 3 / encoding 1  → format 4（BMP，连续码位 + 恒定 idDelta 压段；表长超过 64KB 时自动省略）
 *
 * 合并后字形多（几千到两三万），绝不能一个字符一段——format 4 的 length 是 u16，
 * 一字符一段轻松超 64KB 被读成坏表，所以这里按「码位连续且 gid 等差」压段。
 */
object CmapWriter {

    fun build(map: Map<Int, Int>): ByteArray {
        val bmp = map.filterKeys { it in 0..0xFFFE }.toSortedMap()
        val f4 = buildFormat4(bmp)
        val f12 = buildFormat12(map.toSortedMap())

        val out = ByteArrayOutputStream()
        val count = if (f4 != null) 2 else 1
        writeU16(out, 0)                 // version
        writeU16(out, count)
        var offset = 4 + count * 8
        if (f4 != null) {
            writeU16(out, 3); writeU16(out, 1); writeU32(out, offset.toLong())
            offset += f4.size
        }
        writeU16(out, 3); writeU16(out, 10); writeU32(out, offset.toLong())
        if (f4 != null) out.write(f4)
        out.write(f12)
        return out.toByteArray()
    }

    private class Seg(val start: Int, val end: Int, val delta: Int, val useArray: Boolean)

    /** format 4：按「码位连续 + gid−cp 恒定」压段；差值放不下 i16 的段走 glyphIdArray */
    private fun buildFormat4(bmp: Map<Int, Int>): ByteArray? {
        if (bmp.isEmpty()) return null
        val segs = ArrayList<Seg>()
        val arrayGids = ArrayList<Int>()
        val arrayPos = HashMap<Int, Int>()      // segIndex → glyphIdArray 起点

        var startCp = -1
        var endCp = -1
        var delta = 0
        var useArray = false
        var runStartGid = 0

        fun closeRun() {
            if (startCp < 0) return
            if (useArray) arrayPos[segs.size] = arrayGids.size
            segs.add(Seg(startCp, endCp, if (useArray) 0 else delta, useArray))
            if (useArray) {
                // 段内按码位顺序补 gid
                var g = runStartGid
                for (i in 0..(endCp - startCp)) { arrayGids.add(g); g++ }
            }
            startCp = -1
        }

        for ((cp, gid) in bmp) {
            if (startCp < 0) {
                startCp = cp; endCp = cp
                delta = gid - cp
                useArray = delta !in Short.MIN_VALUE..Short.MAX_VALUE
                runStartGid = gid
            } else {
                val next = cp == endCp + 1
                val consistent = if (useArray) gid == runStartGid + (cp - startCp) else gid == cp + delta
                if (next && consistent) {
                    endCp = cp
                } else {
                    closeRun()
                    startCp = cp; endCp = cp
                    delta = gid - cp
                    useArray = delta !in Short.MIN_VALUE..Short.MAX_VALUE
                    runStartGid = gid
                }
            }
        }
        closeRun()

        val segCount = segs.size + 1
        var searchRange = 2
        var entrySelector = 0
        while (searchRange * 2 <= segCount * 2) { searchRange *= 2; entrySelector++ }
        val rangeShift = segCount * 2 - searchRange

        val length = 16 + 8 * segCount + 2 * arrayGids.size
        if (length > 65535) return null      // u16 装不下 → 放弃 format 4，靠 format 12

        val out = ByteArrayOutputStream()
        writeU16(out, 4)
        writeU16(out, length)
        writeU16(out, 0)
        writeU16(out, segCount * 2)
        writeU16(out, searchRange)
        writeU16(out, entrySelector)
        writeU16(out, rangeShift)

        for (s in segs) writeU16(out, s.end)
        writeU16(out, 0xFFFF)
        writeU16(out, 0)                        // reservedPad
        for (s in segs) writeU16(out, s.start)
        writeU16(out, 0xFFFF)
        for (s in segs) writeU16(out, s.delta and 0xFFFF)
        writeU16(out, 1)
        for ((i, s) in segs.withIndex()) {
            val v = if (s.useArray) {
                val p = arrayPos[i] ?: 0
                (2 * segCount - 2 * i + 2 * p).coerceIn(0, 65535)
            } else 0
            writeU16(out, v)
        }
        writeU16(out, 0)
        for (g in arrayGids) writeU16(out, g)

        return out.toByteArray()
    }

    /** format 12：码位连续且 gid 连续的分组成 group */
    private fun buildFormat12(map: Map<Int, Int>): ByteArray {
        val groups = ArrayList<IntArray>()
        var startCp = -1
        var endCp = -1
        var startGid = -1
        var prevGid = -1
        for ((cp, gid) in map) {
            if (startCp < 0) {
                startCp = cp; endCp = cp; startGid = gid; prevGid = gid
            } else if (cp == endCp + 1 && gid == prevGid + 1) {
                endCp = cp; prevGid = gid
            } else {
                groups.add(intArrayOf(startCp, endCp, startGid))
                startCp = cp; endCp = cp; startGid = gid; prevGid = gid
            }
        }
        if (startCp >= 0) groups.add(intArrayOf(startCp, endCp, startGid))

        val out = ByteArrayOutputStream()
        writeU16(out, 12)
        writeU16(out, 0)
        writeU32(out, (16 + groups.size * 12).toLong())
        writeU32(out, 0)                        // language
        writeU32(out, groups.size.toLong())
        for (g in groups) {
            writeU32(out, g[0].toLong())
            writeU32(out, g[1].toLong())
            writeU32(out, g[2].toLong())
        }
        return out.toByteArray()
    }

    // 字体表全部是大端序（高字节在前），别写成小端
    private fun writeU16(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeU32(out: ByteArrayOutputStream, v: Long) {
        out.write((v shr 24 and 0xFF).toInt())
        out.write((v shr 16 and 0xFF).toInt())
        out.write((v shr 8 and 0xFF).toInt())
        out.write((v and 0xFF).toInt())
    }
}
