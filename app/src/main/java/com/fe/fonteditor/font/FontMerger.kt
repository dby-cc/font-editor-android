package com.fe.fonteditor.font

/**
 * 多支字体合并成一支（Magisk 字体模块那种「英文 + 中文 + 符号」拆成十几个 ttf 的场景）。
 *
 * 规则：
 *  - 先挑一支**基座**，它的 name / OS/2 / hhea / 度量 / 字重全部保留；
 *  - 其余字体只做「补缺字」：基座 cmap 里没有的码位，才把源字形的轮廓搬进来；
 *  - 源字形的复合字形会先递归展开成轮廓点，再编码成简单字形，所以不用担心组件 gid 重映射；
 *  - advance 按 upm 比例缩放，lsb 取缩放后的包围盒左边；
 *  - 最后重写 glyf / loca / hmtx / cmap / maxp / head / hhea / post。
 *
 * 只支持 TrueType(glyf) 轮廓的基座；CFF 轮廓的字体不能当基座（没有 glyf 可扩）。
 */
object FontMerger {

    class Result(
        val bytes: ByteArray,
        val addedCodepoints: Int,
        val addedGlyphs: Int,
        val glyphCount: Int,
        val skipped: List<String>
    )

    /**
     * 从一堆字体里挑最适合当基座的那支：**cmap 覆盖码位最多**（中文主字体一定赢过英文子集），
     * CFF 轮廓的（不能当基座）直接算 0 分。
     */
    fun pickBaseIndex(fonts: List<ByteArray>): Int {
        var best = 0
        var bestScore = -1
        for (i in fonts.indices) {
            val score = runCatching {
                val sfnt = SfntFont.parse(fonts[i])
                if (sfnt.table("glyf") == null) -1
                else FontModel(sfnt, cacheGlyphs = false).codePointList().size
            }.getOrDefault(-1)
            if (score > bestScore) {
                bestScore = score
                best = i
            }
        }
        return best
    }

    /**
     * @param baseBytes 基座字体（必须是 TrueType 轮廓）
     * @param sourceBytes 要并进来的字体（TTF；CFF 的会被跳过并写进 skipped）
     * @param keepAdvance true = 保留源字形自身步进（按 upm 缩放）；false = 用基座同类字宽估算
     */
    fun merge(baseBytes: ByteArray, sourceBytes: List<ByteArray>, keepAdvance: Boolean = true): Result {
        val baseSfnt = SfntFont.parse(baseBytes)
        if (baseSfnt.table("glyf") == null) {
            throw FontException("基座字体是 CFF 轮廓，没有 glyf 表，不能作为合并基座")
        }
        val base = FontModel(baseSfnt, cacheGlyphs = false)
        val upmBase = base.unitsPerEm.toFloat().coerceAtLeast(1f)

        // 现有字形（保持原始字节，复合字形的组件 gid 不变，所以不用动）
        val glyphs = ArrayList<ByteArray>(base.numGlyphs + 2048)
        val advances = ArrayList<Int>(base.numGlyphs + 2048)
        val lsbs = ArrayList<Int>(base.numGlyphs + 2048)
        for (gid in 0 until base.numGlyphs) {
            glyphs.add(base.glyphRaw(gid))
            advances.add(base.advance(gid))
            lsbs.add(base.lsb(gid))
        }

        val cps = HashMap<Int, Int>(base.codePointList().size * 2)
        for (cp in base.codePointList()) cps[cp] = base.gidOf(cp)

        var addedCps = 0
        var addedGlyphs = 0
        var newMaxPoints = 0
        var newMaxContours = 0
        val skipped = ArrayList<String>()

        for (src in sourceBytes) {
            val sm = try {
                val sfnt = SfntFont.parse(src)
                if (sfnt.table("glyf") == null) {
                    skipped.add("CFF 轮廓（无 glyf 表）")
                    continue
                }
                FontModel(sfnt, cacheGlyphs = false)
            } catch (e: Exception) {
                skipped.add("解析失败：${e.message}")
                continue
            }
            val scale = upmBase / sm.unitsPerEm.toFloat().coerceAtLeast(1f)

            for (cp in sm.codePointList()) {
                if (cps.containsKey(cp)) continue
                val sgid = sm.gidOf(cp)
                if (sgid == 0) continue
                val g = sm.glyph(sgid)
                if (g.isEmpty) continue

                val scaled = if (kotlin.math.abs(scale - 1f) < 0.0001f) g else g.transformed(scale, scale, 0f, 0f)
                val encoded = GlyphCodec.encode(scaled)
                if (encoded.isEmpty()) continue

                val bbox = scaled.bounds()
                val adv = if (keepAdvance) {
                    Math.round(sm.advance(sgid) * scale)
                } else {
                    // 不保留原宽：给一个略宽于墨迹的步进，避免字挤在一起
                    Math.round((bbox[2] - bbox[0]) * 1.06f)
                }
                glyphs.add(encoded)
                advances.add(adv)
                lsbs.add(Math.round(bbox[0]))
                cps[cp] = glyphs.size - 1
                addedCps++
                addedGlyphs++
                if (scaled.pointCount() > newMaxPoints) newMaxPoints = scaled.pointCount()
                if (scaled.contours.size > newMaxContours) newMaxContours = scaled.contours.size
            }
        }

        val numGlyphs = glyphs.size
        val (glyf, loca) = GlyphCodec.buildGlyf(glyphs)

        // hmtx：全部写成 (advance, lsb) 四字一节，numberOfHMetrics = numGlyphs
        val hmtx = ByteArray(numGlyphs * 4)
        for (i in 0 until numGlyphs) {
            ByteIO.putU16(hmtx, i * 4, advances[i])
            ByteIO.putU16(hmtx, i * 4 + 2, lsbs[i])
        }

        // head：indexToLocFormat = 1
        val head = (baseSfnt.table("head") ?: ByteArray(54)).copyOf()
        if (head.size >= 54) ByteIO.putU16(head, 50, 1)
        // 包围盒取基座原值（合并进来的字通常不会超出太多，交给渲染端容错）

        // hhea：numberOfHMetrics
        val hhea = (baseSfnt.table("hhea") ?: ByteArray(36)).copyOf()
        if (hhea.size >= 36) ByteIO.putU16(hhea, 34, numGlyphs)

        // maxp：numGlyphs + 点数/轮廓上限（取基座与新字的较大值）
        val maxp = (baseSfnt.table("maxp") ?: ByteArray(32)).copyOf()
        if (maxp.size >= 32) {
            ByteIO.putU16(maxp, 4, numGlyphs)
            val basePoints = ByteIO.u16(maxp, 6)
            val baseContours = ByteIO.u16(maxp, 8)
            if (newMaxPoints > basePoints) ByteIO.putU16(maxp, 6, newMaxPoints)
            if (newMaxContours > baseContours) ByteIO.putU16(maxp, 8, newMaxContours)
        }

        // OS/2：更新首尾码位索引
        val os2 = baseSfnt.table("OS/2")?.copyOf()
        if (os2 != null && os2.size >= 68) {
            val first = cps.keys.minOrNull() ?: 0
            val last = cps.keys.maxOrNull() ?: 0
            ByteIO.putU16(os2, 64, first.coerceIn(0, 0xFFFF))
            ByteIO.putU16(os2, 66, last.coerceIn(0, 0xFFFF))
        }

        val cmap = CmapWriter.build(cps)

        // post 改成 format 3（无名），避免 format 2 的字形名数目对不上
        val post = ByteArray(32)
        ByteIO.putU32(post, 0, 0x00030000L)
        ByteIO.putU16(post, 8, 0)                 // underlinePosition
        ByteIO.putU16(post, 10, 0)                // underlineThickness

        val tables = HashMap<String, ByteArray>()
        for ((k, v) in baseSfnt.tables) tables[k] = v
        tables.remove("CFF ")
        tables.remove("CFF2")
        tables["glyf"] = glyf
        tables["loca"] = loca
        tables["hmtx"] = hmtx
        tables["cmap"] = cmap
        tables["head"] = head
        tables["hhea"] = hhea
        tables["maxp"] = maxp
        tables["post"] = post
        if (os2 != null) tables["OS/2"] = os2

        val out = SfntWriter.build(SfntFont.VER_TRUETYPE, tables)
        // 立刻回读校验，坏表要在导出前就炸出来
        val check = FontModel(SfntFont.parse(out), cacheGlyphs = false)
        if (check.numGlyphs != numGlyphs) {
            throw FontException("合并后字形数校验失败：写入 $numGlyphs，读回 ${check.numGlyphs}")
        }

        return Result(out, addedCps, addedGlyphs, numGlyphs, skipped)
    }
}
