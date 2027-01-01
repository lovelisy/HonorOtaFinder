package github.lovelisy.honorotafinder

import github.lovelisy.honorotafinder.data.AnnLine
import github.lovelisy.honorotafinder.data.AnnounceFormat
import github.lovelisy.honorotafinder.data.Announcement
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnounceFormatTest {

    @Test
    fun bodySplitsIntoParagraphsAndBullets() {
        val a = Announcement(
            id = "x", title = "v2.9.3 更新", date = "2027-01-01", tag = "更新",
            body = "v2.9.3 已发布：\n• 第一条\n• 第二条\n最后说明",
            html = "<b>v2.9.3 已发布：</b>\n• 第一条\n• 第二条\n最后说明",
        )
        val lines = AnnounceFormat.lines(a)
        assertEquals(
            listOf(
                AnnLine(false, "v2.9.3 已发布："),
                AnnLine(true, "第一条"),
                AnnLine(true, "第二条"),
                AnnLine(false, "最后说明"),
            ),
            lines,
        )
    }

    @Test
    fun htmlFallbackKeepsLineBreaksAndDecodesEntities() {
        val html = "<b>标题</b><br>• 条目 &amp; 说明<br>尾部 &lt;tag&gt; <a href=\"x\">链接</a>"
        val lines = AnnounceFormat.lines("", html)
        assertEquals(
            listOf(
                AnnLine(false, "标题"),
                AnnLine(true, "条目 & 说明"),
                AnnLine(false, "尾部 <tag> 链接"),
            ),
            lines,
        )
    }

    @Test
    fun htmlBlockElementsBecomeLines() {
        val html = "<p>第一段</p><ul><li>甲</li><li>乙</li></ul><p>第二段</p>"
        val lines = AnnounceFormat.lines("", html)
        assertEquals(
            listOf(
                AnnLine(false, "第一段"),
                AnnLine(true, "甲"),
                AnnLine(true, "乙"),
                AnnLine(false, "第二段"),
            ),
            lines,
        )
    }

    @Test
    fun blankLinesAreDropped() {
        val lines = AnnounceFormat.parse("导语\n\n\n• 甲\n\n- 乙\n* 丙\n")
        assertEquals(
            listOf(
                AnnLine(false, "导语"),
                AnnLine(true, "甲"),
                AnnLine(true, "乙"),
                AnnLine(true, "丙"),
            ),
            lines,
        )
    }
}
