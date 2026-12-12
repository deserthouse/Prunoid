package io.github.deserthouse.prunoid

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批甲 A4：结果明细里的原因码不得以裸字符串回流到界面层——引擎/ViewModel 只放稳定代码串
 *  （[io.github.deserthouse.prunoid.ui.operations.OpReason] 与 BulkPlanExecutor 的两个常量），
 *  展示统一经 operationDetailText 翻译。否则中文界面又会出现英文原因。 */
class ReasonCodeGuardTest {

    private val literals = listOf(
        "\"pm restore failed\"", "\"pm disable failed\"", "\"ifw write failed\"", "\"ifw remove failed\"",
        "\"protected\"", "\"ledger write failed, change rolled back\"", "\"ledger write failed, rollback incomplete\"",
    )

    private fun kotlin(rel: String): String = GuardRoot.get().resolve("kotlin/io/github/deserthouse/prunoid/$rel").readText()

    @Test
    fun `原因码只以常量形式出现`() {
        for (rel in listOf("core/engine/BulkPlanExecutor.kt", "ui/AppViewModel.kt", "ui/operations/OperationCenter.kt")) {
            val text = kotlin(rel)
            for (lit in literals) {
                val bare = text.lines().filter { lit in it && "const val" !in it }
                assertTrue("$rel 里有裸原因串 $lit——改用常量", bare.isEmpty())
            }
        }
    }

    @Test
    fun `失败行的可见文本与读屏描述都经本地化`() {
        val row = kotlin("ui/FailureItemRow.kt")
        assertTrue("FailureItemRow 必须用 operationDetailText 翻译原因", "operationDetailText(item.detail)" in row)
        // 其余界面文件不得把 detail 直接送进 Text
        for (rel in listOf("ui/ResultSheet.kt", "ui/DetailScreen.kt", "ui/SdkManageScreen.kt")) {
            val text = kotlin(rel)
            assertFalse("$rel 不应直接渲染 item.detail", Regex("""Text\(\s*(item|f|it)\.detail\b""").containsMatchIn(text))
        }
    }
}
