package io.github.deserthouse.prunoid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35.1（批丁 D1–D3 / 外部审查 PR01–PR03）：写路径几条不变量的源码守卫。
 *
 *  ViewModel 依赖 Android、无法在 JVM 上直接跑（行为由设备冒烟门禁覆盖）；这里按文本窗口守住：
 *  写后回读的范围与口径、账本写失败时的撤销、IFW 只动账本可证归属的条目。
 *  守卫是护栏不是证明——每条断言都对应一段确实存在过的错误代码。 */
class PostWriteRefreshGuardTest {

    private fun vm() = GuardRoot.get().resolve("kotlin/io/github/deserthouse/prunoid/ui/AppViewModel.kt").readText()

    @Test
    fun `写后回读统一走 refreshAfterWrite，范围是实际动过的包`() {
        val text = vm()
        assertTrue("统一回读用严格版现场读（区分读到与没读到）", "engine.readLiveDisabledStrict(touched)" in text)
        assertFalse("旧的批量回读函数不得残留", "publishAfterBulk" in text)
        // 批量：成功分支与混合回滚分支都回读 exec.touched——写入、撤销、撤销未完成的包都在其中
        assertEquals(2, Regex("""refreshAfterWrite\(exec\.touched\)""").findAll(text).count())
        assertFalse("混合回滚不得只回读撤销未完成的包", "refreshAfterWrite(undo.leftover)" in text)
        // 混合回滚的结果带净写入计数（有条目失败但有已记账的写入时不判“失败”）
        val mixed = text.substringAfter("if (unrecorded.isNotEmpty()) {").substringBefore("// 批Q4（B04）+批T2 收尾")
        assertTrue("compWritten = recordedComps" in mixed)
    }

    @Test
    fun `账本写失败时规则文件写回原文`() {
        val text = vm()
        // 常规应用、管理页单行开启、未识别组件三个入口都先留原文；整应用恢复不经这里
        assertTrue(
            "三个入口都要先读规则文件原文",
            Regex("""val (?:ifwBefore|before) = (?:if \(engineSnapshot == Engine\.IFW\) )?engine\.readIfwFile\(""")
                .findAll(text).count() == 3,
        )
        // 常规应用、管理页单行开启、未识别组件、批量撤销，四处都把文件写回留底的原文
        assertEquals(4, Regex("""engine\.rollbackIfw\(pkg, (?:ifwBefore|before)\)""").findAll(text).count())
        // 终态文案不再拼在“N 条已应用”后面（证据帧 G23）
        assertFalse("okText + note" in text)
    }

    @Test
    fun `IFW 只动账本可证归属的条目`() {
        val text = vm()
        // 单行关闭：扫描命中的组件先与账本取交，没有记录的不交给引擎。
        // 批戊（E5）：目标集收进 RestoreAccounting.sdkOffTargets——管理页行上的“本工具可恢复 N”读同一个函数
        assertTrue("val targets = RestoreAccounting.sdkOffTargets(" in text)
        assertTrue("val ifwRemove = targets.ifwRemove" in text)
        assertTrue("val pmTargets = targets.pmTargets" in text)
        assertTrue("engine.removeIfwTracked(pkg, ifwRemove.toSet())" in text)
        assertTrue("RestoreAccounting.SdkOffInput(ifwRemove, ifwOwned, pmTargets, perItem, r2.isSuccess)" in text)
        // 整应用恢复同理
        assertTrue("val ifwTargets = RestoreAccounting.ifwRestoreTargets(ifwCh)" in text)
        assertTrue("if (ifwTargets.isNotEmpty()) engine.removeIfw(scanned.packageName, ifwTargets)" in text)
        // 写入时记归属：四个 IFW 写入口都调 ifwPreExisting
        assertEquals(4, Regex("""RestoreAccounting\.ifwPreExisting\(""").findAll(text).count())
    }

    /** 0.35.1（批丁 D6c）：接收器规则此前写在系统不认的 <receiver> 下，IFW 引擎下从未真正生效。
     *  守住三处：启动时换名（只在 root 模式）、每次改写规则文件时换名、构建器不再产出 <receiver>。 */
    @Test
    fun `legacy receiver rules are migrated at startup in root mode and on every rewrite`() {
        val vm = vm()
        val eng = GuardRoot.get().resolve("kotlin/io/github/deserthouse/prunoid/core/engine/DisableEngine.kt").readText()
        assertTrue("if (first && s.workMode == \"root\") migrateLegacyReceiverRules()" in vm)
        assertTrue("OpCoordinator.write { withContext(Dispatchers.IO) { engine.migrateLegacyReceiverRules() } }" in vm)
        assertEquals(2, Regex("""parseUpToDate\(before\)""").findAll(eng).count())
        assertTrue("grep -l '<receiver'" in eng)
        val builder = eng.substringAfter("object IfwXmlBuilder").substringBefore("class DisableEngine")
        assertTrue("\"receiver\" -> \"broadcast\"" in builder)
        assertFalse("构建器不得再产出 <receiver 标签", "\"receiver\" -> \"receiver\"" in builder)
    }
}
