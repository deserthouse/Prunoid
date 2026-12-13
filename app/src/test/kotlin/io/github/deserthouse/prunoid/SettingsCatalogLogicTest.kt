package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.ui.ArchiveFrame
import io.github.deserthouse.prunoid.ui.archiveFrame
import io.github.deserthouse.prunoid.ui.archiveScrollTarget
import io.github.deserthouse.prunoid.ui.archiveWholeVisible
import io.github.deserthouse.prunoid.ui.currentLanguageOption
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批乙 B2/B7：语言选项归类、资料展开后的滚动位置、面板骨架的高度与停泊位（纯函数）。 */
@OptIn(ExperimentalMaterial3Api::class)
class SettingsCatalogLogicTest {

    // ── 档案：正文 = 资料之前的内容（高 hu）+ 资料（高 hd）+ 末尾留白（高 t），视口高 v
    //    滚动上限 = hu + hd + t − v ──
    private fun target(hu: Int, hd: Int, t: Int, v: Int): Int =
        archiveScrollTarget(hu + hd + t - v, v, hd, t)

    @Test
    fun `资料比视口高时资料的开头贴住视口上沿`() {
        // 滚动值 = hu：视口第一行就是资料的第一行
        assertEquals(300, target(hu = 300, hd = 1500, t = 20, v = 400))
        assertEquals(50, target(hu = 50, hd = 500, t = 20, v = 400))
    }

    @Test
    fun `资料放得下时滚到底`() {
        // 上方内容比视口高：滚到底，整块资料连同上方内容的末尾一起看
        assertEquals(170, target(hu = 300, hd = 250, t = 20, v = 400))
    }

    @Test
    fun `整块内容都放得下时不滚动`() {
        assertEquals(0, target(hu = 100, hd = 200, t = 20, v = 400))
    }

    @Test
    fun `当前语种归到选项值`() {
        assertEquals("zh-CN", currentLanguageOption("zh-CN"))
        assertEquals("zh-CN", currentLanguageOption("zh-Hans-CN"))
        assertEquals("en", currentLanguageOption("en-US"))
        assertEquals("", currentLanguageOption(""))
        assertEquals("", currentLanguageOption("ja-JP"))
    }

    // ── 面板骨架：竖屏窗口 2400；拖柄与系统栏内边距共 189（chrome），骨架可用 2211；底部固定区高 252。
    //    面板全高不过半屏（252 + 骨架 ≤ 1011）时半高与放大两个停泊位重合；内容长时半高停泊位 offset = 1200，
    //    八成屏高停泊位 offset = 2400 − (189 + 1731) = 480 ──
    private val avail = 2211
    private val full = 2400
    private val footer = 252
    private val chrome = full - avail
    private val long = 2000      // 正文自然高度远超露出部分
    private val short = 489      // 正文自然高度不足半屏

    private fun frame(offset: Float?, natural: Int = long) =
        archiveFrame(avail, full, offset, footer, natural)

    /** 折叠行底边到窗口顶边的距离（像素）——面板停在任何位置都应该是同一个值 */
    private fun footerBottom(f: ArchiveFrame, offset: Float) = offset + chrome + f.footerTopPx + footer

    @Test
    fun `内容长时首次打开停在半高——折叠行贴在半高停泊位的底边`() {
        val f = frame(full / 2f)
        assertEquals(1011 - 252, f.bodyPx)
        assertEquals(f.bodyPx, f.footerTopPx)
        assertEquals(1731, f.heightPx)
        // 面板位置还没初始化（第一帧）时按半高排
        assertEquals(f, frame(null))
    }

    @Test
    fun `内容长时上拖放大——正文变高而面板总高与折叠行位置不变`() {
        val half = frame(1200f)
        val top = frame(avail - half.heightPx.toFloat())
        assertEquals("面板总高不随停泊位变，否则锚点会跟着手指走", half.heightPx, top.heightPx)
        assertEquals(top.heightPx - footer, top.bodyPx)
        assertTrue(top.bodyPx > half.bodyPx)
        assertEquals(footerBottom(half, 1200f), footerBottom(top, 480f))
        // 两个停泊位之间（拖动或过渡中）：折叠行仍贴着面板露出部分的底边
        assertEquals(footerBottom(half, 1200f), footerBottom(frame(840f), 840f))
    }

    @Test
    fun `内容矮时面板贴着内容取高——首次打开不空出半屏，折叠行紧随正文`() {
        val f = frame(null, natural = short)
        assertEquals(489 + 252, f.heightPx)
        assertEquals(489, f.bodyPx)
        assertEquals("折叠行紧随正文", f.bodyPx, f.footerTopPx)
        // 停在它自己的停泊位上（面板全高 = 骨架 + 拖柄与系统栏）也是同样的排布
        assertEquals(f, frame((full - f.heightPx - chrome).toFloat(), natural = short))
    }

    @Test
    fun `内容矮时展开资料——面板跟着内容长高，折叠行落在面板底边`() {
        val grown = 1200
        val atHalf = frame(null, natural = grown)
        // 停在它自己的停泊位上（面板全高 = 骨架 + 拖柄与系统栏）
        val opened = frame((full - atHalf.heightPx - chrome).toFloat(), natural = grown)
        assertEquals(grown + 252, opened.heightPx)
        assertEquals("正文按自然高度", grown, opened.bodyPx)
        assertEquals("面板全高过半屏，半高停泊位随之出现", true, opened.heightPx + chrome > full / 2)
        assertEquals(opened.heightPx - footer, opened.footerTopPx)
    }

    @Test
    fun `放大停泊位上总高刚变的那一趟按整张可见排布——不问上一帧的面板位置`() {
        // 贴着内容取高的面板停在放大停泊位上，展开资料后自然高度逐帧在长
        val hug = frame(null, natural = 786)
        val staleOffset = (full - hug.heightPx - chrome).toFloat()
        val grown = 1500
        // 按上一帧的位置排：露出高度只有上一帧的 1038，折叠行停在上一帧的高度，而面板顶边已经
        // 按新总高上移——折叠行在屏上被抬高（新总高 − 上一帧总高）
        assertEquals(1038 - footer, frame(staleOffset, natural = grown).footerTopPx)
        val fresh = archiveFrame(avail, full, staleOffset, footer, grown, wholeVisible = true)
        assertEquals(1731, fresh.heightPx)
        assertEquals("正文占满放大后的面板", 1731 - footer, fresh.bodyPx)
        assertEquals("折叠行贴回骨架底边", 1731 - footer, fresh.footerTopPx)
        assertEquals(
            "屏上的位置与停在放大停泊位时一致",
            footerBottom(frame(avail - 1731f), 480f),
            footerBottom(fresh, 480f),
        )
    }

    @Test
    fun `矮面板停在重合的半高停泊位上——与放大停泊位同一个排布`() {
        val f = frame(null, natural = short)
        // material3：面板全高不过半屏时，半高停泊位落在面板自己的高度上（与放大重合），面板贴着屏底
        assertTrue("这个样本的全高不过半屏", chrome + f.heightPx <= full / 2)
        assertEquals(f, frame((full - f.heightPx - chrome).toFloat(), natural = short))
    }

    @Test
    fun `横屏不设半高停泊位——直接开到八成屏高`() {
        // 横屏窗口 1080 高，骨架可用 891：offset = avail − most
        val f = archiveFrame(891, 1080, 891 - 675f, footer, long)
        assertEquals(675, f.heightPx)
        assertEquals(675 - footer, f.bodyPx)
    }

    // ── 骨架总高刚变过的那一趟：面板是不是整张都在屏上 ──
    @Test
    fun `放大停泊位上长高的那一趟整张可见`() {
        assertTrue(archiveWholeVisible(full, avail, heightPx = 1731, lastHeightPx = 1038, target = SheetValue.Expanded))
    }

    @Test
    fun `矮面板长高——停在重合的半高停泊位上也会升到放大，整张可见`() {
        assertTrue("长到分家", archiveWholeVisible(full, avail, 1731, short + footer, SheetValue.PartiallyExpanded))
        assertTrue("还没长到分家", archiveWholeVisible(full, avail, 900, short + footer, SheetValue.PartiallyExpanded))
    }

    @Test
    fun `高面板一直停在半高时只露半屏——半高停泊位不随高度变，读到的位置本来就是对的`() {
        assertFalse(archiveWholeVisible(full, avail, 1731, 1500, SheetValue.PartiallyExpanded))
    }

    @Test
    fun `高面板在半高上缩成矮面板——停泊位重合，面板贴回屏底`() {
        assertTrue(archiveWholeVisible(full, avail, short + footer, 1731, SheetValue.PartiallyExpanded))
    }

    @Test
    fun `拖过头不越界、走向隐藏不低于半高、可用高度反常不抛异常`() {
        assertEquals(frame(480f), frame(100f))
        assertEquals(frame(1200f), frame(2000f))
        val odd = archiveFrame(100, 1080, null, footer, long)
        assertTrue(odd.bodyPx >= 0 && odd.heightPx >= 0)
    }
}
