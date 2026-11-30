package com.fe.fonteditor.font

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 纯 JVM 单测：用系统自带字体验证解析、TTC 拆包、重打包、字形替换。
 * 没有设备时靠它确认字体引擎是正确的。
 */
class FontEngineTest {

    private fun pick(): File? {
        val candidates = listOf(
            "C:/Windows/Fonts/msyh.ttc",
            "C:/Windows/Fonts/simsun.ttc",
            "C:/Windows/Fonts/arial.ttf",
            "C:/Windows/Fonts/segoeui.ttf"
        )
        return candidates.map { File(it) }.firstOrNull { it.exists() && it.length() > 0 }
    }

    @Test
    fun parseAndSerialize() {
        val f = pick() ?: return
        val data = f.readBytes()
        val type = FontConverter.detect(data)
        val fonts = FontConverter.explode(data, f.name)
        assertTrue("至少解析出一支字体", fonts.isNotEmpty())

        for (e in fonts) {
            val model = FontModel(SfntFont.parse(e.bytes))
            assertTrue(model.numGlyphs > 0)
            assertTrue(model.unitsPerEm > 0)
            assertTrue(model.cmap.isNotEmpty())
            assertTrue(model.familyName.isNotBlank())

            // 重新打包后必须仍是合法字体
            val again = FontModel(SfntFont.parse(model.sfnt.serialize()))
            assertEquals(model.numGlyphs, again.numGlyphs)
            assertEquals(model.unitsPerEm, again.unitsPerEm)
            assertEquals(model.cmap.size, again.cmap.size)
        }
        println("detect=$type fonts=${fonts.size}")
    }

    @Test
    fun glyphOutlinesDecode() {
        val f = pick() ?: return
        val fonts = FontConverter.explode(f.readBytes(), f.name)
        val model = FontModel(SfntFont.parse(fonts.first().bytes))
        if (!model.hasScalableOutlines) return
        val cp = model.codePointList().firstOrNull { it > 0x20 && it < 0x7F } ?: return
        val gid = model.gidOf(cp)
        val glyph = model.glyph(gid)
        assertTrue("字形 $gid 应该有轮廓", glyph.contours.isNotEmpty())
        assertTrue(glyph.pointCount() > 0)
        val adv = model.advance(gid)
        assertTrue(adv > 0)

        // 简单字形编码后应能再解出来，点数一致
        val encoded = GlyphCodec.encode(glyph)
        assertTrue(encoded.isNotEmpty())
        val back = GlyphCodec.decodeSimple(encoded)
        assertEquals(glyph.contours.size, back.contours.size)
        println("cp=$cp gid=$gid points=${glyph.pointCount()} adv=$adv")
    }

    @Test
    fun replaceSameFontKeepsMetrics() {
        val f = pick() ?: return
        val fonts = FontConverter.explode(f.readBytes(), f.name)
        val base = FontModel(SfntFont.parse(fonts.first().bytes))
        if (!base.hasScalableOutlines) return

        val cps = base.codePointList().filter { it in 0x41..0x5A }.take(6)
        if (cps.isEmpty()) return

        val items = cps.map { FontReplacer.Item(it, it) }
        val res = FontReplacer.replace(base, base, items, keepAdvance = true)
        assertTrue(res.replaced > 0)

        val out = FontModel(SfntFont.parse(res.bytes))
        assertEquals(base.numGlyphs, out.numGlyphs)
        assertEquals(base.unitsPerEm, out.unitsPerEm)
        for (cp in cps) {
            val gid = base.gidOf(cp)
            assertEquals("字宽应保持不变 U+%04X".format(cp), base.advance(gid), out.advance(gid))
            val g = out.glyph(gid)
            assertTrue("替换后应仍有轮廓 U+%04X".format(cp), g.contours.isNotEmpty())
        }
        println("replaced=${res.replaced} skipped=${res.skipped} bytes=${res.bytes.size}")
    }

    @Test
    fun unzipMtzLikeArchive() {
        val f = pick() ?: return
        val fonts = FontConverter.explode(f.readBytes(), f.name)
        val ttf = fonts.first().bytes
        val tmp = File.createTempFile("fonttest", ".mtz")
        java.util.zip.ZipOutputStream(tmp.outputStream()).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("fonts/theme_font.ttf"))
            zos.write(ttf)
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("description.xml"))
            zos.write("<x/>".toByteArray())
            zos.closeEntry()
        }
        val out = FontConverter.extractZipFonts(tmp.readBytes())
        tmp.delete()
        assertTrue("应能从压缩包取出字体", out.isNotEmpty())
        val m = FontModel(SfntFont.parse(out.first().bytes))
        assertTrue(m.numGlyphs > 0)
        assertEquals("压缩包里的字体应保持原有字形数", FontModel(SfntFont.parse(ttf)).numGlyphs, m.numGlyphs)
        println("unzip fonts=${out.size} label=${out.first().label}")
    }

    @Test
    fun bakeSizeAndWeight() {
        val f = pick() ?: return
        val fonts = FontConverter.explode(f.readBytes(), f.name)
        val ttf = fonts.first().bytes
        val base = FontModel(SfntFont.parse(ttf))
        if (!base.hasScalableOutlines) return

        val baked = FontBaker.bake(ttf, 140f, 900)
        val out = FontModel(SfntFont.parse(baked))
        assertEquals("字形数不变", base.numGlyphs, out.numGlyphs)
        assertEquals("em 不变", base.unitsPerEm, out.unitsPerEm)
        assertEquals("字重写进 OS/2", 900, out.weightClass)

        val cp = out.codePointList().firstOrNull { it in 0x41..0x7A } ?: return
        val gid = base.gidOf(cp)
        val advBase = base.advance(gid)
        val advOut = out.advance(gid)
        assertTrue("放大后字宽应显著变大 base=$advBase out=$advOut", advOut > advBase * 1.5f)

        // 关键：外扩是移动顶点，不是复制轮廓 → 点数不变、体积不涨
        val ptsBase = base.glyph(gid).pointCount()
        val ptsOut = out.glyph(gid).pointCount()
        assertEquals("加粗不应增加点数（不是复制轮廓）", ptsBase, ptsOut)
        assertTrue(
            "加粗后体积不该暴涨 baked=${baked.size} orig=${ttf.size}",
            baked.size < ttf.size * 1.25f + 1024 * 1024
        )

        // 字形确实变宽了（外扩生效）
        val b0 = base.glyph(gid).bounds()
        val b1 = out.glyph(gid).bounds()
        val w0 = b0[2] - b0[0]
        val w1 = b1[2] - b1[0]
        assertTrue("加粗后包围盒应更宽 w0=$w0 w1=$w1", w1 > w0 * 2f)
        println("bake cp=$cp adv $advBase->$advOut pts=$ptsOut bbox $w0->$w1 bytes=${baked.size}")
    }

    @Test
    fun otfToTrueTypeRoundTrip() {
        val f = pick() ?: return
        val fonts = FontConverter.explode(f.readBytes(), f.name)
        val ttf = fonts.first().bytes
        if (!SfntFont.isSfnt(ttf)) return
        val converted = FontConverter.toTrueType(ttf)
        val m = FontModel(SfntFont.parse(converted))
        assertEquals(FontModel(SfntFont.parse(ttf)).numGlyphs, m.numGlyphs)
        assertEquals(SfntFont.VER_TRUETYPE, SfntFont.parse(converted).version)
        println("toTrueType bytes=${converted.size} kind=${m.fontKind}")
    }
}
