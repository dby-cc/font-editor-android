package com.fe.fonteditor.font

/** 一支字体在模块里扮演的角色 */
enum class FontRole(val label: String) {
    CJK("中文"),
    LATIN("英文"),
    SYMBOL("符号"),
    OTHER("其他")
}

/**
 * 模块里 system/fonts 下一堆字体，靠名字猜（Roboto / XiangHeHeiSC / ZhuZiHeiS-B）容易错，
 * 这里直接数码位：汉字区有多少、拉丁有多少，按覆盖范围定性。
 * 主中文字体 = 汉字码位最多的那支；主英文字体 = 拉丁多而汉字少的那支。
 */
object FontClassifier {

    class Stats(
        val total: Int,
        val cjk: Int,
        val latin: Int,
        val symbol: Int,
        val role: FontRole
    ) {
        fun summary(): String = when (role) {
            FontRole.CJK -> "中文 $cjk 字"
            FontRole.LATIN -> "英文 $latin 字"
            FontRole.SYMBOL -> "符号 $symbol 个"
            FontRole.OTHER -> "码位 $total 个"
        }
    }

    fun stats(model: FontModel): Stats {
        val cps = model.codePointList()
        var cjk = 0
        var latin = 0
        var symbol = 0
        for (cp in cps) {
            when {
                cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF ||
                    cp in 0xF900..0xFAFF || cp in 0x20000..0x2FA1F -> cjk++
                cp in 0x20..0x7E -> latin++
                cp < 0x20 -> Unit
                else -> symbol++
            }
        }
        val role = when {
            cjk >= 300 -> FontRole.CJK
            latin >= 52 && cjk < 300 -> FontRole.LATIN
            symbol >= latin + cjk -> FontRole.SYMBOL
            else -> FontRole.OTHER
        }
        return Stats(cps.size, cjk, latin, symbol, role)
    }

    fun statsOf(bytes: ByteArray): Stats? =
        runCatching { stats(FontModel(SfntFont.parse(bytes), cacheGlyphs = false)) }.getOrNull()

    /** 挑主中文字体（汉字最多）；没有中文就挑拉丁最多的 */
    fun pickPrimary(fonts: List<EmbeddedFont>): Int {
        var best = 0
        var score = -1L
        for (i in fonts.indices) {
            val s = statsOf(fonts[i].bytes) ?: continue
            val v = s.cjk.toLong() * 1000L + s.total
            if (v > score) {
                score = v
                best = i
            }
        }
        return best
    }
}
