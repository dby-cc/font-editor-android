package com.fe.fonteditor.font

import java.nio.charset.StandardCharsets
import java.util.TreeMap

/** 字体相关异常，界面层直接展示 message */
class FontException(message: String) : Exception(message)

/** 大端二进制读写工具 */
object ByteIO {
    fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF
    fun i8(b: ByteArray, i: Int): Int = b[i].toInt()
    fun u16(b: ByteArray, i: Int): Int = (u8(b, i) shl 8) or u8(b, i + 1)
    fun i16(b: ByteArray, i: Int): Int {
        val v = u16(b, i)
        return if (v >= 0x8000) v - 0x10000 else v
    }
    fun u32(b: ByteArray, i: Int): Long = (u16(b, i).toLong() shl 16) or u16(b, i + 2).toLong()
    fun i32(b: ByteArray, i: Int): Int = (u16(b, i) shl 16) or u16(b, i + 2)

    fun tag(b: ByteArray, i: Int): String = String(b, i, 4, StandardCharsets.US_ASCII)

    fun putU16(b: ByteArray, i: Int, v: Int) {
        b[i] = ((v shr 8) and 0xFF).toByte()
        b[i + 1] = (v and 0xFF).toByte()
    }

    fun putU32(b: ByteArray, i: Int, v: Long) {
        b[i] = ((v shr 24) and 0xFF).toByte()
        b[i + 1] = ((v shr 16) and 0xFF).toByte()
        b[i + 2] = ((v shr 8) and 0xFF).toByte()
        b[i + 3] = (v and 0xFF).toByte()
    }

    fun pad4(n: Int): Int = (n + 3) and 0xFFFFFFFC.toInt()

    fun checksum(b: ByteArray, off: Int, len: Int): Long {
        var sum = 0L
        val end = off + len
        var i = off
        while (i < end) {
            var word = 0L
            for (k in 0 until 4) {
                val idx = i + k
                val v = if (idx < b.size) (b[idx].toInt() and 0xFF).toLong() else 0L
                word = (word shl 8) or v
            }
            sum = (sum + word) and 0xFFFFFFFFL
            i += 4
        }
        return sum
    }
}

/** 单个 SFNT 字体：版本号 + 表字典 */
class SfntFont(val version: Int, val tables: MutableMap<String, ByteArray>) {

    fun table(tag: String): ByteArray? = tables[tag]

    fun serialize(): ByteArray = SfntWriter.build(version, tables)

    val tableTags: List<String> get() = tables.keys.toList()

    companion object {
        const val TAG_TTCF = 0x74746366
        const val VER_TRUETYPE = 0x00010000
        const val VER_OTTO = 0x4F54544F
        const val VER_TRUE = 0x74727565

        fun isTtc(data: ByteArray): Boolean =
            data.size >= 12 && ByteIO.i32(data, 0) == TAG_TTCF

        fun isSfnt(data: ByteArray): Boolean {
            if (data.size < 12) return false
            val v = ByteIO.i32(data, 0)
            return v == VER_TRUETYPE || v == VER_OTTO || v == VER_TRUE
        }

        fun isCffOutlines(font: SfntFont): Boolean =
            font.tables.containsKey("CFF ") || font.tables.containsKey("CFF2")

        /** 解析指定偏移处的 SFNT */
        fun parse(data: ByteArray, offset: Int): SfntFont {
            if (offset + 12 > data.size) throw FontException("字体文件不完整")
            val ver = ByteIO.i32(data, offset)
            val numTables = ByteIO.u16(data, offset + 4)
            if (numTables <= 0 || numTables > 512) throw FontException("表数量异常：$numTables")
            val map = LinkedHashMap<String, ByteArray>()
            for (i in 0 until numTables) {
                val rec = offset + 12 + i * 16
                if (rec + 16 > data.size) break
                val tag = ByteIO.tag(data, rec)
                val off = ByteIO.u32(data, rec + 8).toInt()
                val len = ByteIO.u32(data, rec + 12).toInt()
                if (off < 0 || len < 0 || off + len > data.size || len == 0) continue
                map[tag] = data.copyOfRange(off, off + len)
            }
            if (map.isEmpty()) throw FontException("未找到任何字体表")
            return SfntFont(ver, map)
        }

        fun parse(data: ByteArray): SfntFont = parse(data, 0)

        /** TTC 内子字体数量 */
        fun ttcCount(data: ByteArray): Int {
            if (!isTtc(data)) return 1
            return ByteIO.u32(data, 8).toInt()
        }

        fun ttcOffset(data: ByteArray, index: Int): Int {
            if (!isTtc(data)) return 0
            return ByteIO.u32(data, 12 + index * 4).toInt()
        }
    }
}

/** 把表字典重新打包成合法 SFNT（重算校验和、偏移、head.checkSumAdjustment） */
object SfntWriter {

    fun build(version: Int, tables: Map<String, ByteArray>, copyTables: Boolean = true): ByteArray {
        val sorted = TreeMap<String, ByteArray>()
        for ((k, v) in tables) sorted[k] = if (copyTables) v.copyOf() else v
        // head 始终用副本（要清零 checkSumAdjustment，不能污染传入的表）
        if (!copyTables) sorted["head"]?.let { sorted["head"] = it.copyOf() }
        // head 的 checkSumAdjustment 先清零
        sorted["head"]?.let { if (it.size >= 12) ByteIO.putU32(it, 8, 0L) }

        val n = sorted.size
        var searchRange = 16
        var entrySelector = 0
        while (searchRange * 2 <= n * 16) {
            searchRange *= 2
            entrySelector++
        }
        val rangeShift = n * 16 - searchRange
        val headerSize = 12 + n * 16

        val offsets = HashMap<String, Int>()
        var cursor = ByteIO.pad4(headerSize)
        for ((k, v) in sorted) {
            offsets[k] = cursor
            cursor = ByteIO.pad4(cursor + v.size)
        }
        val out = ByteArray(cursor)
        ByteIO.putU32(out, 0, version.toLong() and 0xFFFFFFFFL)
        ByteIO.putU16(out, 4, n)
        ByteIO.putU16(out, 6, searchRange)
        ByteIO.putU16(out, 8, entrySelector)
        ByteIO.putU16(out, 10, rangeShift)

        var rec = 12
        for ((k, v) in sorted) {
            val tagBytes = k.toByteArray(StandardCharsets.US_ASCII)
            System.arraycopy(tagBytes, 0, out, rec, minOf(4, tagBytes.size))
            val off = offsets[k]!!
            ByteIO.putU32(out, rec + 4, ByteIO.checksum(v, 0, v.size))
            ByteIO.putU32(out, rec + 8, off.toLong())
            ByteIO.putU32(out, rec + 12, v.size.toLong())
            System.arraycopy(v, 0, out, off, v.size)
            rec += 16
        }

        // 整体校验和 → 反填 head.checkSumAdjustment
        val headOff = offsets["head"]
        if (headOff != null && headOff + 12 <= out.size) {
            val total = ByteIO.checksum(out, 0, out.size)
            val adj = (0xB1B0AFBAL - total) and 0xFFFFFFFFL
            ByteIO.putU32(out, headOff + 8, adj)
        }
        return out
    }
}
