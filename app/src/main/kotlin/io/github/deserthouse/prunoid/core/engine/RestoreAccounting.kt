package io.github.deserthouse.prunoid.core.engine

/** 0.32.1（第六轮审查 R6-02）：恢复记账算术——纯函数。
 *
 *  关闭 SDK 的分桶记账/计数（批Y4/Y4b）与整应用恢复的回执缺失处理（批Y6）原先写在
 *  AppViewModel 的协程体里，依赖 Android、无法 JVM 测试，正确性只有设备实证。这里把
 *  "给定命中组件、账本桶、逐项回执、IFW 改写结果 → 各桶应减掉哪些组件、成功/失败各多少"
 *  抽成可表驱动测试的函数；VM 只负责取数、调用引擎与落账。 */
internal object RestoreAccounting {

    /** pm enable 逐项回执：组件 → 是否成功；缺失的回执一律按失败计 */
    data class SdkOffInput(
        /** 本次从规则文件移除的组件——只含账本可证归属的（0.35.1 / PR01：调用方先与 ifwOwned 取交，
         *  没有记录的现场条目不交给引擎） */
        val removed: Collection<String>,
        /** 账本 IFW 桶里本工具新增的组件（[ifwOwned]） */
        val ifwOwned: Set<String>,
        /** 账本 PM 桶负责、且非外部预存的组件（本次 pm enable 的目标） */
        val pmTargets: Collection<String>,
        val pmReceipts: List<Pair<String, Boolean>>,
        /** IFW 规则文件改写是否成功 */
        val ifwOk: Boolean,
    )

    data class SdkOffResult(
        /** 本工具实际负责、本次应恢复的组件——失败/部分文案的计数口径（批Y4） */
        val ownedTargets: Set<String>,
        val restoredOwned: Int,
        val failedCount: Int,
        /** 应从 IFW 桶减掉的组件（仅当 IFW 改写成功） */
        val ifwRestored: Set<String>,
        /** 应从 PM 桶减掉的组件（按逐项成功回执） */
        val pmRestored: Set<String>,
    ) {
        /** 全失败：账本原样保留，恢复依据不丢 */
        val allFailed: Boolean get() = failedCount > 0 && restoredOwned == 0
        /** 部分失败：成功的组件撤账，失败的保持禁用并入可重试明细 */
        val partial: Boolean get() = failedCount > 0 && restoredOwned > 0
    }

    /** 关闭 SDK：哪些组件算"本工具负责"、其中多少已恢复、各桶减掉什么 */
    fun sdkOff(i: SdkOffInput): SdkOffResult {
        val targets = i.pmTargets.toSet()
        val pmOk = i.pmReceipts.filter { it.second }.map { it.first }.toSet()
        // 批Y4：按桶记账——IFW 桶只在其文件改写成功时才减组件，PM 桶按逐项回执减；
        // 同一组件被两桶共同负责时，两边都成功才算恢复（此前只要 pm 回执成功就把组件从两个桶里
        // 一起减掉——IFW 规则其实还留在盘上，成了没有恢复记录的孤儿规则）
        val ifwRestored = if (i.ifwOk) i.removed.toSet() else emptySet()
        val pmRestored = targets.intersect(pmOk)
        val owned = i.removed.filter { it in i.ifwOwned || it in targets }.toSet()
        fun restored(c: String) = (c !in i.ifwOwned || i.ifwOk) && (c !in targets || c in pmOk)
        val restoredOwned = owned.count { restored(it) }
        return SdkOffResult(owned, restoredOwned, owned.size - restoredOwned, ifwRestored, pmRestored)
    }

    /** 批戊（E5）：关闭某个 SDK 时，真正会交给引擎去恢复的组件。管理页应用行上的“本工具可恢复 N”与
     *  关闭路径（[io.github.deserthouse.prunoid.ui.AppViewModel.setSdkForApp] 的 off 分支）必须同源——
     *  行上写多少、点下去就恢复多少。
     *  - [matched]：该 SDK 在这个应用里命中的组件；[matchedByOthers]：同一应用里其他 SDK 规则命中的组件；
     *  - 仍被其他规则引用的组件不算（关闭 A 不能破坏 B，批BB RV-03 语义②）；
     *  - PM 桶只算本工具负责、且非外部预存的；IFW 只算账本可证由本工具新增的（[ifwOwned]）。 */
    data class SdkOffTargets(
        val removed: Set<String>,
        val effective: Set<String>,
        val pmTargets: List<String>,
        val ifwOwned: Set<String>,
        val ifwRemove: List<String>,
    ) {
        /** 点“恢复”会去动的组件（两个桶的并集） */
        val restorable: Set<String> get() = ifwRemove.toSet() + pmTargets
    }

    fun sdkOffTargets(
        matched: Collection<String>,
        matchedByOthers: Collection<String>,
        entry: AppliedRulesStore.AppliedEntry?,
    ): SdkOffTargets {
        val removed = matched.toSet()
        val effective = removed - matchedByOthers.toSet()
        val pm = entry?.pm
        val pmTargets = if (pm == null) emptyList()
        else effective.filter { c -> c in pm.components && c !in pm.preExisting }
        val ifwOwned = ifwOwned(entry?.ifw)
        return SdkOffTargets(removed, effective, pmTargets, ifwOwned, effective.filter { it in ifwOwned })
    }

    /** 本次操作新造成的禁用 = 执行成功集里、写前现场并未停用的组件（账本写失败时据此撤销） */
    fun newlyDisabled(okComps: Collection<String>, disabledBefore: Set<String>): List<String> =
        okComps.filter { it !in disabledBefore }.distinct()

    // ── 0.35.1（批丁 D1 / 外部审查 PR01）：IFW 条目的归属 ──────────────────────────

    /** IFW 桶里可证由本工具新增的组件 = 记录 − 写入前已在规则文件里的（桶的 preExisting）。
     *  本版本之前写的桶没有来源信息（IFW 桶的 preExisting 恒空）：记录即视为本工具写入——
     *  关闭与恢复照记录移除。这是旧账本的边界，随版本说明披露。 */
    fun ifwOwned(bucket: AppliedRulesStore.EngineChange?): Set<String> =
        bucket?.components.orEmpty().toSet() - bucket?.preExisting.orEmpty().toSet()

    /** IFW 写入前的归属判定（对齐 pmOwnership）。[presentBefore] = 引擎报告的“请求的条目里，写入前
     *  已经在同名规则文件里的类名”；[ownedBefore] = 写入前账本 IFW 桶里本工具自己的条目——它们是本工具
     *  早先写的，重复应用不得被记成“原有条目”而丢掉归属。返回应入账的 preExisting（类名）。 */
    fun ifwPreExisting(presentBefore: Collection<String>, ownedBefore: Set<String>): List<String> =
        presentBefore.distinct().filter { it !in ownedBefore }

    /** 整应用恢复时 IFW 侧要移除的类名 = 桶内记录 − 写入前已有的（外部条目保持不动）。 */
    fun ifwRestoreTargets(bucket: AppliedRulesStore.EngineChange?): Set<String> = ifwOwned(bucket)

    data class AppRestoreInput(
        val pmTargets: Collection<String>,
        val pmReceipts: List<Pair<String, Boolean>>,
        /** IFW 规则移除是否成功（账本没有 IFW 桶时调用方按成功传入） */
        val ifwOk: Boolean,
    )

    data class AppRestoreResult(val pmFailCount: Int, val ok: Boolean)

    /** 整应用恢复：pm 逐项回执折成失败数；IFW 或 pm 任一失败即整体失败（账本不删） */
    fun appRestore(i: AppRestoreInput): AppRestoreResult {
        // 批Y6（R5-17）：回执缺失按失败计——per-item 入口在校验异常时返回空表，
        // "零回执"不能当"零失败"，否则组件仍停用时就把账本删了
        val pmFail = i.pmTargets.size - i.pmReceipts.count { it.second }
        return AppRestoreResult(pmFail, i.ifwOk && pmFail == 0)
    }

    /** 桶减掉已恢复组件与该 SDK 的意图；组件与意图都空了返回 null（双桶全空=删除条目，修 R04-b 复活问题） */
    fun minusBucket(
        b: AppliedRulesStore.EngineChange?,
        restored: Set<String>,
        ruleId: String,
    ): AppliedRulesStore.EngineChange? =
        b?.copy(
            components = b.components.filter { it !in restored },
            types = b.types.filterKeys { it !in restored },
            preExisting = b.preExisting.filter { it !in restored },
            // 批BB RV-02：关闭 SDK 同步终止该桶内对此 SDK 的意图
            ruleIds = b.ruleIds - ruleId,
            prevState = b.prevState?.filterKeys { it !in restored },
        )?.takeIf { it.components.isNotEmpty() || it.ruleIds.isNotEmpty() }

    // ── 0.33.1：PM 组件的"写入前状态"——恢复回原状、账本写失败时据此撤销 ──────────

    /** PM 侧视为"已禁用"的状态名（DisableEngine.stateName 的取值） */
    val PM_DISABLED = setOf("DISABLED", "DISABLED_USER", "DISABLED_UNTIL_USED")

    /** 写入前的归属与状态。
     *  @property preExisting 写入前已禁用（非本工具新增，恢复跳过）
     *  @property prevState   非本工具已有的各组件写入前状态（默认态 / 已启用 / 已禁用），记账用 */
    data class PmOwnership(val preExisting: List<String>, val prevState: Map<String, String>)

    /** PM 写入前的归属判定。[states]=写入前该包全部组件的状态，null=读不出来；
     *  [owned]=账本 PM 桶已负责的组件（本工具自己的写入，不算外部既有——重复 apply 不得污染成"原本已禁用"）。
     *  返回 null=[states] 未知：调用方按"状态未知"记账，恢复时保守用"启用"。 */
    fun pmOwnership(
        targets: Collection<String>,
        states: Map<String, String>?,
        owned: Set<String>,
    ): PmOwnership? {
        if (states == null) return null
        val fresh = targets.distinct().filter { it !in owned }
            .associateWith { states[it] ?: PmStateSnapshot.DEFAULT }
        return PmOwnership(
            preExisting = fresh.filterValues { it in PM_DISABLED }.keys.toList(),
            prevState = fresh,
        )
    }

    /** 恢复某组件应执行的 pm 命令：写入前是默认态→回默认态，是显式启用→回启用；
     *  状态未知 / 旧账本 → 启用（原行为） */
    fun restoreCmd(prevState: Map<String, String>?, comp: String): PmStateSnapshot.Cmd =
        prevState?.get(comp)?.let { PmStateSnapshot.cmdFor(it) } ?: PmStateSnapshot.Cmd.ENABLE

    fun restoreActions(
        pkg: String, prevState: Map<String, String>?, comps: Collection<String>,
    ): List<PmStateSnapshot.Action> =
        comps.map { PmStateSnapshot.Action(pkg, it, restoreCmd(prevState, it)) }

    /** 账本写失败时的撤销命令：本次新造成的禁用（写入前不是禁用态）各自回到写入前状态。
     *  写入前状态未知返回 null——分不清哪些是外部既有禁用，不能贸然启用 */
    fun rollbackActions(
        pkg: String, okComps: Collection<String>, statesBefore: Map<String, String>?,
    ): List<PmStateSnapshot.Action>? {
        if (statesBefore == null) return null
        return okComps.distinct().mapNotNull { c ->
            val st = statesBefore[c] ?: PmStateSnapshot.DEFAULT
            if (st in PM_DISABLED) null else PmStateSnapshot.Action(pkg, c, PmStateSnapshot.cmdFor(st))
        }
    }
}
