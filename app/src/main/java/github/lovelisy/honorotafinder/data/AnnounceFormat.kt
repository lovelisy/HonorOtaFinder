package github.lovelisy.honorotafinder.data

/** 公告正文的一行：bullet=true 表示「• 」开头的条目，否则是普通段落。 */
data class AnnLine(val bullet: Boolean, val text: String)

/**
 * 公告正文排版：把 body（保留换行）或 html（<br>/</p>/<li> 转为换行）拆成逐行内容。
 * 之前直接把 Html.fromHtml(html).toString() 丢进单个 Text，换行会被折叠成空格，
 * 整篇公告挤成一大段；这里按行拆开，交给界面逐段 / 逐条渲染。
 */
object AnnounceFormat {

    private val BR = Regex("(?i)<br\\s*/?>")
    private val BLOCK_END = Regex("(?i)</(p|div|li|h[1-6]|tr|ul|ol)>")
    private val LI_OPEN = Regex("(?i)<li[^>]*>")
    private val TAG = Regex("<[^>]+>")

    fun lines(a: Announcement): List<AnnLine> = lines(a.body, a.html)

    fun lines(body: String, html: String): List<AnnLine> {
        val raw = if (body.isNotBlank()) body else htmlToText(html)
        return parse(raw)
    }

    fun parse(raw: String): List<AnnLine> = raw
        .replace("\r\n", "\n").replace('\r', '\n')
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { line ->
            when {
                line.startsWith("•") || line.startsWith("·") -> AnnLine(true, line.drop(1).trim())
                line.startsWith("- ") || line.startsWith("* ") -> AnnLine(true, line.drop(2).trim())
                else -> AnnLine(false, line)
            }
        }
        .filter { it.text.isNotEmpty() }

    /** 把公告 html 片段转成保留换行的纯文本（实体解码 + 去掉标签）。 */
    fun htmlToText(html: String): String {
        if (html.isBlank()) return ""
        var s = html
        s = BR.replace(s, "\n")
        s = BLOCK_END.replace(s, "\n")
        s = LI_OPEN.replace(s, "\n• ")
        s = TAG.replace(s, "")
        s = s.replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
        return s.lines().joinToString("\n") { it.trim() }.trim()
    }
}
