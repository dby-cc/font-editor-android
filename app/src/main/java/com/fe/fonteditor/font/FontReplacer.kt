package com.fe.fonteditor.font

import java.util.LinkedHashMap

/** 字体替换：把 A 字体里某些字符的字形，换成 B 字体里同码位（或指定码位）的字形 */
object FontReplacer {

    data class Item(val baseCp: Int, val sourceCp: Int)

    data class Result(
        val bytes: ByteArray,
        val replaced: Int,
        val skipped: Int
    )

    fun replace(
        base: FontModel,
        source: FontModel,
        items: List<Item>,
        keepAdvance: Boolean
    ): Result {
        if (base.glyf == null) throw FontException("原字体不是 TrueType 轮廓，无法替换字形")
        if (source.glyf == null) throw FontException("替换源是 CFF/OpenType 轮廓，暂不支持读取其字形，请换用 TTF 字体作为替换源")
        if (base.unitsPerEm <= 0 || source.unitsPerEm <= 0) throw FontException("字体度量异常")

        val scale = base.unitsPerEm.toFloat() / source.unitsPerEm.toFloat()

        // base gid -> source gid
        val pairs = LinkedHashMap<Int, Int>()
        var skipped = 0
        for (it in items) {
            val bg = base.gidOf(it.baseCp)
            val sg = source.gidOf(it.sourceCp)
            if (bg <= 0 || sg <= 0) {
                skipped++
                continue
            }
            pairs[bg] = sg
        }
        if (pairs.isEmpty()) throw FontException("没有可替换的字符（源字体缺少对应字形）")

        val glyphBytes = ArrayList<ByteArray>(base.numGlyphs)
        val advances = IntArray(base.numGlyphs)
        val lsbs = IntArray(base.numGlyphs)

        for (gid in 0 until base.numGlyphs) {
            val srcGid = pairs[gid]
            if (srcGid == null) {
                glyphBytes.add(base.glyphRaw(gid))
                advances[gid] = base.advance(gid)
                lsbs[gid] = base.lsb(gid)
                continue
            }
            val srcGlyph = source.glyph(srcGid)
            val srcAdv = source.advance(srcGid) * scale
            val baseAdv = base.advance(gid)
            val targetAdv = if (keepAdvance) baseAdv else Math.round(srcAdv)
            val dx = if (keepAdvance) (baseAdv - srcAdv) / 2f else 0f
            val moved = srcGlyph.transformed(scale, scale, dx, 0f)
            val encoded = GlyphCodec.encode(moved)
            glyphBytes.add(encoded)
            advances[gid] = targetAdv
            lsbs[gid] = if (encoded.isEmpty()) 0 else Math.round(moved.bounds()[0])
        }

        val (glyfBytes, locaBytes) = GlyphCodec.buildGlyf(glyphBytes)

        val tables = LinkedHashMap<String, ByteArray>()
        for ((k, v) in base.sfnt.tables) tables[k] = v.copyOf()
        tables["glyf"] = glyfBytes
        tables["loca"] = locaBytes

        val hmtx = ByteArray(base.numGlyphs * 4)
        for (gid in 0 until base.numGlyphs) {
            ByteIO.putU16(hmtx, gid * 4, advances[gid].coerceIn(0, 65535))
            ByteIO.putU16(hmtx, gid * 4 + 2, lsbs[gid].coerceIn(-32768, 32767))
        }
        tables["hmtx"] = hmtx

        val head = tables["head"]?.copyOf()
        if (head != null && head.size >= 54) {
            ByteIO.putU16(head, 50, 1) // indexToLocFormat = long
            tables["head"] = head
        }
        val hhea = tables["hhea"]?.copyOf()
        if (hhea != null && hhea.size >= 36) {
            ByteIO.putU16(hhea, 34, base.numGlyphs)
            tables["hhea"] = hhea
        }

        val out = SfntFont(SfntFont.VER_TRUETYPE, tables as MutableMap<String, ByteArray>).serialize()
        return Result(out, pairs.size, skipped)
    }
}
