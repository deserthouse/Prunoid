package io.github.deserthouse.prunoid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 批甲 A5 附带：指标卡标签放不下时按"主体 / 括号限定语"两行显示——这里只测拆分规则。 */
class SplitQualifierTest {

    @Test
    fun `有括号限定语时拆成主体与从左括号起的限定语`() {
        assertEquals(listOf("命中次数", "（跨应用）"), splitQualifier("命中次数（跨应用）"))
        assertEquals(listOf("Hits", "(cross-app)"), splitQualifier("Hits (cross-app)"))
        assertEquals(listOf("已管组件", "(按账本)"), splitQualifier("已管组件 (按账本)"))
    }

    @Test
    fun `没有括号或括号在开头时只有一段`() {
        assertEquals(listOf("独立 SDK"), splitQualifier("独立 SDK"))
        assertEquals(listOf("(x) y"), splitQualifier("(x) y"))
        assertEquals(listOf(""), splitQualifier(""))
    }
}
