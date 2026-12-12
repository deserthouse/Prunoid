package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.core.rules.descriptionLead
import org.junit.Assert.assertEquals
import org.junit.Test

/** 批甲 A7：档案卡的"用途一句话"取自描述首句（只用现有字段，不依赖界面语言）。
 *  样本取自内置快照的真实描述。 */
class DescriptionLeadTest {

    @Test
    fun `只有一句且不超过上限时整段就是用途一句话`() {
        val d = "火山引擎 DataFinder 数据分析 SDK：应用日志采集与用户行为分析。"
        assertEquals(d, descriptionLead(d))
    }

    @Test
    fun `多句描述取首句`() {
        val d = "App Startup 库提供了一种直接，高效的方法来在应用程序启动时初始化组件。" +
            "库开发人员和应用程序开发人员都可以使用 App Startup 来简化启动顺序并显式设置初始化顺序。" +
            "App Startup 允许您定义共享单个内容提供程序的组件初始化程序，而不必为需要初始化的每个组件定义单独的内容提供程序。" +
            "这可以大大缩短应用启动时间。"
        assertEquals("App Startup 库提供了一种直接，高效的方法来在应用程序启动时初始化组件。", descriptionLead(d))
    }

    @Test
    fun `首句超过上限时在上限内的最后一个停顿处截断`() {
        val d = "Batch Android SDK 允许你通过高度个性化的推送通知和应用内消息，在 Android 应用中构建有意义的沟通体验。"
        assertEquals("Batch Android SDK 允许你通过高度个性化的推送通知和应用内消息…", descriptionLead(d))
    }

    @Test
    fun `没有句末标点`() {
        // 短于上限：原样返回
        assertEquals("AVPro Video 是一个用于高级视频播放的跨平台 Unity 插件",
            descriptionLead("AVPro Video 是一个用于高级视频播放的跨平台 Unity 插件"))
        // 长于上限：在停顿处截断
        val zbar = "ZBar 是一个用于从各种来源读取条码的开源软件套件, 它支持许多流行的条码类型, 包括 EAN-13/UPC-A, UPC-E, EAN-8, " +
            "Code 128, Code 39, 交叉 2/5 码(Interleaved 2 of 5)和二维码(QR Code)"
        assertEquals("ZBar 是一个用于从各种来源读取条码的开源软件套件, 它支持许多流行的条码类型…", descriptionLead(zbar))
    }

    @Test
    fun `空描述与换行分隔`() {
        assertEquals("", descriptionLead("   "))
        assertEquals("第一行用途。", descriptionLead("第一行用途。\n第二行补充。"))
    }
}
