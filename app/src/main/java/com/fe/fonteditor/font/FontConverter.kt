package com.fe.fonteditor.font

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import org.tukaani.xz.XZInputStream

enum class ContainerType { TTF, OTF, TTC, MTZ, HWT, ZIP, UNKNOWN }

/** 容器里拆出来的一支字体 */
class EmbeddedFont(
    val label: String,
    val fileName: String,
    val bytes: ByteArray,
    val note: String = ""
)

object FontConverter {

    private const val ZIP_MAGIC = 0x504B0304
    private const val ZIP_MAGIC_EMPTY = 0x504B0506

    fun detect(data: ByteArray): ContainerType {
        if (data.size < 4) return ContainerType.UNKNOWN
        val magic = ByteIO.i32(data, 0)
        if (magic == ZIP_MAGIC || magic == ZIP_MAGIC_EMPTY) return ContainerType.MTZ
        if (SfntFont.isTtc(data)) return ContainerType.TTC
        if (SfntFont.isSfnt(data)) {
            return if (magic == SfntFont.VER_OTTO) ContainerType.OTF else ContainerType.TTF
        }
        return ContainerType.UNKNOWN
    }

    /** 把任意容器统一解出一支支字体（TTC 拆子字体、MTZ/ZIP 取内部字体） */
    fun explode(data: ByteArray, fileNameHint: String = ""): List<EmbeddedFont> {
        return when (detect(data)) {
            ContainerType.TTC -> splitTtc(data)
            ContainerType.MTZ, ContainerType.HWT, ContainerType.ZIP -> extractZipFonts(data)
            ContainerType.TTF, ContainerType.OTF -> {
                val sfnt = SfntFont.parse(data)
                val model = FontModel(sfnt)
                listOf(
                    EmbeddedFont(
                        label = "${model.familyName} ${model.subFamily}".trim(),
                        fileName = baseName(fileNameHint).ifBlank { model.familyName } + ".ttf",
                        bytes = data,
                        note = model.fontKind
                    )
                )
            }
            ContainerType.UNKNOWN -> throw FontException("无法识别的文件格式，请选择 .ttf / .otf / .ttc / .mtz / .hwt")
        }
    }

    /** OTF → TTF（仅限 glyf 轮廓的 OTF；CFF 轮廓要重画字形） */
    fun toTrueType(bytes: ByteArray): ByteArray {
        val sfnt = SfntFont.parse(bytes)
        if (sfnt.table("glyf") == null) {
            throw FontException("这支 OTF 是 CFF 轮廓，转 TTF 要重画字形，暂未实现")
        }
        val tables = HashMap<String, ByteArray>()
        for ((k, v) in sfnt.tables) tables[k] = v.copyOf()
        tables.remove("CFF ")
        tables.remove("CFF2")
        val out = SfntWriter.build(SfntFont.VER_TRUETYPE, tables)
        FontModel(SfntFont.parse(out)) // 立刻回读校验一次
        return out
    }

    /** 容器类型的中文名（界面展示用） */
    fun containerLabel(t: ContainerType, fileName: String = ""): String = when (t) {
        ContainerType.TTF -> "TTF 单字体"
        ContainerType.OTF -> "OTF 单字体"
        ContainerType.TTC -> "TTC 字体集"
        ContainerType.MTZ, ContainerType.ZIP ->
            if (fileName.lowercase().endsWith(".hwt")) "HWT 主题包" else "MTZ/ZIP 压缩包"
        ContainerType.HWT -> "HWT 主题包"
        ContainerType.UNKNOWN -> "未知格式"
    }

    /** TTC → 逐个 TTF */
    fun splitTtc(data: ByteArray): List<EmbeddedFont> {
        if (!SfntFont.isTtc(data)) throw FontException("不是 TTC 集合文件")
        val count = SfntFont.ttcCount(data)
        if (count <= 0 || count > 64) throw FontException("TTC 子字体数量异常：$count")
        val out = ArrayList<EmbeddedFont>(count)
        for (i in 0 until count) {
            val off = SfntFont.ttcOffset(data, i)
            if (off <= 0 || off >= data.size) continue
            val sfnt = try {
                SfntFont.parse(data, off)
            } catch (e: Exception) {
                continue
            }
            val model = try {
                FontModel(sfnt)
            } catch (e: Exception) {
                null
            }
            val family = model?.familyName ?: "子字体${i + 1}"
            val sub = model?.subFamily ?: ""
            val label = "${family} ${sub}".trim() + "  (#${i + 1})"
            out.add(
                EmbeddedFont(
                    label = label,
                    fileName = sanitize(family + if (sub.isNotBlank()) "-$sub" else "") + ".ttf",
                    bytes = sfnt.serialize(),
                    note = model?.fontKind ?: ""
                )
            )
        }
        if (out.isEmpty()) throw FontException("TTC 中没有可用的字体")
        return out
    }

    /**
     * MTZ / ZIP（含 Magisk 字体模块）→ 内部 TTF / OTF / TTC。
     *
     * 真实 Magisk 字体模块的形态（已按实际模块包核对）：
     *   module.prop / customize.sh / service.sh / fonts.xml / font_fallback.xml
     *   system/fonts/Roboto.ttf.xz、SourceHanSans.ttc.xz、XiangHeHeiSC.ttf.xz …
     * 所以字体是 **xz 压缩的，且不可靠后缀**：一律先按魔数解压（XZ / GZIP），
     * 再按文件头嗅探 sfnt（0x00010000 / OTTO / true / ttcf）。内层 zip 递归一层。     */
    fun extractZipFonts(data: ByteArray): List<EmbeddedFont> {
        val out = ArrayList<EmbeddedFont>()
        val entries = ArrayList<String>()
        var budget = 600L * 1024 * 1024

        fun scan(zipData: ByteArray, depth: Int) {
            ZipInputStream(ByteArrayInputStream(zipData)).use { zis ->
                var entry = zis.nextEntry
                var guard = 0
                while (entry != null && guard++ < 8000) {
                    val name = entry.name ?: ""
                    if (!entry.isDirectory) {
                        if (entries.size < 60) entries.add(name)
                        val bytes = readEntry(zis, minOf(budget, 128L * 1024 * 1024))
                        budget -= bytes.size
                        var payload = bytes
                        if (bytes.size >= 32) {
                            val unpacked = inflate(bytes, name, budget)
                            if (unpacked != null) {
                                budget -= unpacked.size
                                payload = unpacked
                            }
                        }
                        if (payload.size >= 512) {
                            when {
                                isZipData(payload) && depth < 2 -> runCatching { scan(payload, depth + 1) }
                                SfntFont.isTtc(payload) -> runCatching { out.addAll(splitTtc(payload)) }
                                SfntFont.isSfnt(payload) -> addSingle(payload, name, out)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        try {
            scan(data, 0)
        } catch (e: FontException) {
            throw e
        } catch (e: Exception) {
            throw FontException("压缩包解包失败：${e.message}")
        }

        if (out.isEmpty()) {
            throw FontException(
                if (entries.isEmpty()) "压缩包是空的或不是合法 zip"
                else "压缩包里没找到字体（共 ${entries.size} 个条目，前几条：" +
                    entries.take(6).joinToString(" / ") + "）"
            )
        }
        return out
    }

    /** 去掉 .xz/.gz/.bz2/.lz4 这类压缩后缀，得到显示用文件名 */
    private fun stripCompressSuffix(name: String): String {
        var s = name
        while (true) {
            val lower = s.lowercase()
            val hit = listOf(".xz", ".gz", ".lz4", ".bz2", ".lzma").firstOrNull { lower.endsWith(it) }
            if (hit == null) return s
            s = s.substring(0, s.length - hit.length)
        }
    }

    private fun isZipData(d: ByteArray): Boolean {
        if (d.size < 4) return false
        val m = ByteIO.i32(d, 0)
        return m == ZIP_MAGIC || m == ZIP_MAGIC_EMPTY
    }

    private fun isXzData(d: ByteArray): Boolean =
        d.size >= 6 && d[0] == 0xFD.toByte() && d[1] == 0x37.toByte() && d[2] == 0x7A.toByte() &&
            d[3] == 0x58.toByte() && d[4] == 0x5A.toByte() && d[5] == 0x00.toByte()

    private fun isGzipData(d: ByteArray): Boolean =
        d.size >= 2 && d[0] == 0x1F.toByte() && d[1] == 0x8B.toByte()

    /** 按魔数解压，不认扩展名；不是压缩数据就返回 null */
    private fun inflate(data: ByteArray, name: String, budget: Long): ByteArray? {
        val limit = minOf(maxOf(budget, 0L), 128L * 1024 * 1024)
        if (limit <= 0) return null
        val lower = name.lowercase()
        return runCatching {
            when {
                isXzData(data) || lower.endsWith(".xz") || lower.endsWith(".lzma") ->
                    XZInputStream(ByteArrayInputStream(data)).use { readStream(it, limit) }
                isGzipData(data) || lower.endsWith(".gz") ->
                    GZIPInputStream(ByteArrayInputStream(data)).use { readStream(it, limit) }
                else -> null
            }
        }.getOrNull()
    }

    private fun readStream(ins: InputStream, limit: Long): ByteArray {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = ins.read(buf)
            if (n <= 0) break
            total += n
            if (total > limit) break
            bos.write(buf, 0, n)
        }
        return bos.toByteArray()
    }

    private fun addSingle(bytes: ByteArray, name: String, out: MutableList<EmbeddedFont>) {
        val clean = stripCompressSuffix(name)
        val label = runCatching {
            val m = FontModel(SfntFont.parse(bytes))
            "${m.familyName} ${m.subFamily}".trim()
        }.getOrDefault(clean)
        val ext = if (runCatching { SfntFont.isCffOutlines(SfntFont.parse(bytes)) }.getOrDefault(false)) ".otf" else ".ttf"
        out.add(
            EmbeddedFont(
                label = label.ifBlank { clean },
                fileName = sanitize(baseName(clean)).ifBlank { "font" } + ext,
                bytes = bytes,
                note = name
            )
        )
    }

    private fun readEntry(zis: ZipInputStream, limit: Long): ByteArray {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = zis.read(buf)
            if (n <= 0) break
            total += n
            if (total > limit || total > 80L * 1024 * 1024) break
            bos.write(buf, 0, n)
        }
        return bos.toByteArray()
    }

    fun sanitize(name: String): String {
        val bad = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|', '\n', '\r')
        var s = name
        for (c in bad) s = s.replace(c, '_')
        return s.trim().ifBlank { "font" }
    }

    fun baseName(path: String): String {
        val p = path.substringAfterLast('/').substringAfterLast('\\')
        val dot = p.lastIndexOf('.')
        return if (dot > 0) p.substring(0, dot) else p
    }
}
