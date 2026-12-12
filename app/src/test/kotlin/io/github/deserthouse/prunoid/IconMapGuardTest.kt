package io.github.deserthouse.prunoid

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批甲 A11/A12：SDK 图标映射的样本断言与单色名单一致性。
 *  映射表由生成脚本按上游标签匹配得到（撞键后写覆盖曾把推送渠道映到百度、火山引擎），
 *  这里盯住已纠正的样本和否决表；名单与 res 里的矢量文件对账。 */
class IconMapGuardTest {

    private val root = GuardRoot.get()
    private val icons: Map<String, String> = Json.parseToJsonElement(
        root.resolve("assets/icons/lib_icons.json").readText()
    ).jsonObject.mapValues { (_, v) -> v.jsonPrimitive.content }
    private val mono: Set<String> = Json.parseToJsonElement(
        root.resolve("assets/icons/lib_icons_mono.json").readText()
    ).jsonArray.map { it.jsonPrimitive.content }.toSet()
    private val idsByName: Map<String, List<String>> = Json.parseToJsonElement(
        root.resolve("assets/rules/snapshot.json").readText()
    ).jsonObject["sdks"]!!.jsonArray.groupBy({ it.jsonObject["name"]!!.jsonPrimitive.content }) {
        it.jsonObject["id"]!!.jsonPrimitive.content
    }

    private fun assertIcon(name: String, expected: String) {
        val ids = idsByName[name]
        assertTrue("规则快照里没有名为「$name」的条目——样本过期，需要换样本", ids != null && ids.isNotEmpty())
        ids!!.forEach { id -> assertEquals("「$name」($id) 的图标", expected, icons[id]) }
    }

    private fun assertNoIcon(name: String) {
        val ids = idsByName[name]
        assertTrue("规则快照里没有名为「$name」的条目——样本过期，需要换样本", ids != null && ids.isNotEmpty())
        ids!!.forEach { id -> assertFalse("「$name」($id) 不应有图标（人工否决，走字母回退）：实际 ${icons[id]}", id in icons) }
    }

    @Test
    fun `推送渠道不再借用代理变体的图标`() {
        assertIcon("MiPush", "ic_lib_xiaomi")
        assertIcon("OPPO Push", "ic_lib_oppo")
        assertIcon("Oppo Push Service", "ic_lib_oppo")
        assertIcon("Huawei Push", "ic_lib_huawei")
        assertIcon("Meizu Push", "ic_lib_meizu")
        assertIcon("Meizu message push service", "ic_lib_meizu")
        assertIcon("vivo Push", "ic_lib_vivo")
        assertIcon("Vivo message push service", "ic_lib_vivo")
        assertIcon("友盟推送", "ic_lib_umeng")
        assertIcon("阿里移动推送", "ic_lib_aliyun")
    }

    @Test
    fun `同一家的规则拿到自家基础标签的图标`() {
        assertIcon("腾讯移动推送", "ic_lib_tencent_cloud")
        assertIcon("腾讯云语音识别", "ic_lib_tencent_cloud")
        assertIcon("腾讯优图 SDK", "ic_lib_tencent_youtu")
        assertIcon("Google Play Billing", "ic_lib_play_store")
        assertIcon("BarHopper", "ic_lib_google_ml_kit")
        assertIcon("Mtop SDK", "ic_lib_alibaba")
        assertIcon("网易易盾", "ic_lib_netease_shield")
        assertIcon("Sentry", "ic_lib_sentry")   // v16 新增条目，映射表没跟着重新生成时它没有图标
    }

    @Test
    fun `通用词误配的规则名没有图标`() {
        for (name in listOf(
            "AD(X)", "Broadcast SDK for Android",
            "CRI ADX2 Unity 插件", "CRI Sofdec2 Unity 插件", "Google Play Games plugin for Unity",
        )) assertNoIcon(name)
    }

    @Test
    fun `映射到的矢量都在 res 里，单色名单与带主题 tint 的矢量一一对应`() {
        val drawables = root.resolve("res/drawable")
        for ((id, icon) in icons) {
            assertTrue("规则 $id 映射到不存在的矢量 $icon", File(drawables, "$icon.xml").isFile)
        }
        val tintAttr = "?android:attr/colorControlNormal"
        val tinted = drawables.listFiles()!!
            .filter { it.name.startsWith("ic_lib_") && it.name.endsWith(".xml") }
            .filter { tintAttr in it.readText() }
            .map { it.name.removeSuffix(".xml") }
            .toSet()
        assertEquals("单色名单必须等于 res 里根节点带主题 tint 的矢量集合", tinted, mono)
        assertTrue("单色名单不应为空（否则单色图标又回到随窗口主题取色）", mono.isNotEmpty())
    }
}
