package io.github.deserthouse.prunoid.ui

import io.github.deserthouse.prunoid.R
import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.deserthouse.prunoid.core.engine.AppliedRulesStore
import io.github.deserthouse.prunoid.core.engine.BulkPlanExecutor
import io.github.deserthouse.prunoid.core.engine.DisableEngine
import io.github.deserthouse.prunoid.ui.operations.OpReason
import io.github.deserthouse.prunoid.ui.operations.OperationCenter
import io.github.deserthouse.prunoid.ui.operations.OperationItem
import io.github.deserthouse.prunoid.ui.operations.OperationKind
import io.github.deserthouse.prunoid.ui.operations.SelectionDraft
import io.github.deserthouse.prunoid.core.engine.Engine
import io.github.deserthouse.prunoid.core.engine.GuardPolicy
import io.github.deserthouse.prunoid.core.engine.OpCoordinator
import io.github.deserthouse.prunoid.core.engine.RuleActionPlan
import io.github.deserthouse.prunoid.core.engine.IfwRuleFile
import io.github.deserthouse.prunoid.core.engine.RestoreAccounting
import io.github.deserthouse.prunoid.core.engine.PmStateSnapshot
import io.github.deserthouse.prunoid.core.rules.RuleRepository
import io.github.deserthouse.prunoid.core.rules.RuleSubscription
import io.github.deserthouse.prunoid.core.rules.Safety
import io.github.deserthouse.prunoid.core.engine.RuleGuardService
import io.github.deserthouse.prunoid.core.rules.SettingsRepository
import io.github.deserthouse.prunoid.core.rules.SourceUrl
import android.content.Intent
import io.github.deserthouse.prunoid.core.scanner.ScannedApp
import io.github.deserthouse.prunoid.core.scanner.Scanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import kotlinx.coroutines.withContext

/** 列表筛选族（批G2c 自 AppUiState 平铺字段收拢）：全部会话态，导航往返保留、冷启复位 */
data class ListFilters(
    val hitsOnly: Boolean = false,
    val showSystem: Boolean = false,
    val catSel: Set<String> = emptySet(),
    val safety: Safety? = null,
    val appliedOnly: Boolean = false
)

/** About 彩蛋（批G2c；批W 精简）：🐾×7 解锁 → 作者块展开（头像/名字/GitHub 链接） */
data class EasterState(
    val unlocked: Boolean = false,
    val expanded: Boolean = false
)

data class AppUiState(
    val scanning: Boolean = false,
    val apps: List<ScannedApp> = emptyList(),
    val rootGranted: Boolean = false,
    val message: String? = null,
    val engine: Engine = Engine.IFW,   // 详情页当前引擎（可临时切换，不回写默认）
    val defaultEngine: Engine = Engine.IFW, // 批X4（审查 PN-16）：设置页显示的持久默认引擎
    val busyOp: String? = null,        // 进行中的操作名；busy 为派生值（批H：操作级状态）
    val msgSeq: Int = 0,               // 消息序号（同文本连发也能弹 Snackbar）
    val guided: Boolean = false,       // 首启引导已读
    val autoReapply: Boolean = true,   // 自动重应用总开关（控制 RuleGuardService）
    val sources: List<SettingsRepository.SubSource> = listOf(SettingsRepository.OFFICIAL_SOURCE),
    val applied: Map<String, AppliedRulesStore.AppliedEntry> = emptyMap(), // 包名 -> 已应用记录
    val backupKeep: Int = 10,          // 备份保留份数（设置页可调）
    val icons: Map<String, android.graphics.drawable.Drawable> = emptyMap(), // 扫描后后台预载，列表/详情零主线程 binder 调用
    // 批G：现场禁用集（包名→组件类名）。展示层以现场为准；applied 记账只喂恢复。
    val liveDisabled: Map<String, Set<String>> = emptyMap(),
    val ifwTotal: Int = 0,
    // 批BB RV-09：账本损坏标志——恢复区显示重置入口；写操作在 VM 边界拒绝
    val ledgerCorrupted: Boolean = false,
    // 批H 彩蛋（对齐 OptIcon）：About 卡整体可点，🐾×7 解锁作者块（持久化）；碎碎念 🍆×6→💦 烧断
    val easter: EasterState = EasterState(),
    // 批N：工作方式与档位（audit=只读审计；reapply open=启动对账/realtime=常驻）
    val workMode: io.github.deserthouse.prunoid.core.engine.WorkModeInfo =
        io.github.deserthouse.prunoid.core.engine.WorkModeInfo.ROOT,
    val reapplyMode: String = "open",
    val backupEnabled: Boolean = false,
    // 批G2c：列表筛选族（批T8 会话态 + hitsOnly/showSystem 收拢）
    val filters: ListFilters = ListFilters(),
    // 批T2：内置快照可溯源（"2026-09-21 · 2003"）
    val snapshotMeta: String = ""
) {
    // 批H：busy 由 busyOp 派生（UI 读法不变）
    val busy: Boolean get() = busyOp != null
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val appCtx get() = getApplication<Application>()
    private val rules = RuleRepository(app)
    private var scanner = Scanner(appCtx, rules.published)
    private val engine = DisableEngine(app, rules)
    // 批FF-B1①（AA7/方案B S1）：操作结果中心——逐项成败记录，B2/B3 的结果卡与管理面消费
    val opCenter = OperationCenter()
    // 批FF-B1②（方案B S1）：选择草稿——绑定规则代次，刷新后标 stale 提示重审（不自动改选）
    private val _draft = MutableStateFlow<SelectionDraft?>(null)
    val draft: StateFlow<SelectionDraft?> = _draft.asStateFlow()
    val rulesGeneration: Long get() = rules.generation

    fun syncDraft(pkg: String, ruleIds: Set<String>, engine: Engine) {
        val cur = _draft.value
        _draft.value = when {
            ruleIds.isEmpty() -> null
            cur != null && cur.packageName == pkg && cur.ruleIds == ruleIds && cur.engine == engine -> cur
            else -> SelectionDraft(pkg, ruleIds, engine, rules.generation)
        }
    }
    private val applied = AppliedRulesStore(app)
    private val settings = SettingsRepository(app)

    private val _state = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = _state

    init {
        viewModelScope.launch {
            // 主动建立 root shell（首次调用触发 Magisk su 授权请求）
            val root = withContext(Dispatchers.IO) { engine.rootAvailable() }
            _state.update {
                it.copy(rootGranted = root)
            }
            // 批R5（审计 B-4）：无 root 提示只走列表页常驻横幅（原来横幅+Snackbar 同文案双份且每次冷启弹）
        }
        viewModelScope.launch {
            var lastSourceKey: String? = null
            settings.settings.collect { s ->
                // 源注册表变化 → 重建合并视图并重扫（规则集可能变化）
                val srcKey = s.sources.joinToString("|") { it.id + "@" + it.url }
                val sourcesChanged = lastSourceKey != null && srcKey != lastSourceKey
                val first = lastSourceKey == null
                lastSourceKey = srcKey
                rules.setSources(s.sources)
                if (sourcesChanged && !first) { /* 变更才重扫，见下 */ }
                // 0.35.1（批丁 D6c）：root 模式下每次进程启动做一次——把旧的 <receiver> 规则块换成系统认的
                // <broadcast>（只读审计模式不写设备；之后切到 root 模式，下次启动或任何一次写入时再换）
                if (first && s.workMode == "root") migrateLegacyReceiverRules()
                _state.update { st ->
                    st.copy(
                        backupKeep = s.backupKeep,
                        autoReapply = s.autoReapply,
                        easter = EasterState(unlocked = s.easterUnlocked),
                        workMode = io.github.deserthouse.prunoid.core.engine.WorkModeInfo.fromTag(s.workMode),
                        reapplyMode = s.reapplyMode,
                        backupEnabled = s.backupEnabled,
                        guided = s.guided,
                        sources = s.sources,
                        // 用户本次会话未手动切引擎时，跟随设置的默认引擎
                        engine = if (!userTouchedEngine) Engine.entries.first { it.name == s.defaultEngine } else st.engine,
                        defaultEngine = Engine.entries.first { it.name == s.defaultEngine }
                    )
                }
                if (sourcesChanged && !first) rescan()
                // 批X3（审查 R10/PN-02）：三元组变化即刻驱动守护服务生命周期——
                // 原实现只在 Activity onCreate 判定一次，模式切换后旧服务/旧 receiver 不受约束
                // 批己 J1（外部审查 PR06）：判据收到 GuardPolicy——服务的启停只在这一处
                syncGuardService(GuardPolicy.shouldRun(s))
            }
        }
        rescan()
        // 批N：open 档启动对账——applied 记录 vs IFW 现场，缺口提示
        // 批己 J1（外部审查 PR06）：等本次扫描与授权结果就绪再对账，每次进程启动最多一次。此前订阅
        // 设置流、每次发射后 2.5 秒对一次账：改备份份数这类不相干设置也会再弹一遍，也没看总开关——
        // 现在只在总开关开着、档位为“打开时”、Root 模式下做；扫描没完成或还没拿到授权就等着
        viewModelScope.launch {
            combine(settings.settings, state) { s, st -> s to st }
                .first { (s, st) ->
                    s.autoReapply && s.reapplyMode == "open" && s.workMode == "root" &&
                        st.rootGranted && st.apps.isNotEmpty() && st.liveDisabled.isNotEmpty()
                }
            reconcileApplied()
        }
    }

    /** 对账：applied 记录组件 vs 现场禁用集，缺口 = 未覆盖组件数 */
    private suspend fun reconcileApplied() {
        val st = _state.value
        if (!st.rootGranted || st.apps.isEmpty() || st.liveDisabled.isEmpty()) return
        val live = st.liveDisabled
        val gap = st.applied.entries.sumOf { (pkg, e) ->
            val liveSet = live[pkg] ?: return@sumOf 0
            e.components.count { c -> c !in liveSet && c.substringAfterLast('/') !in liveSet }
        }
        if (gap > 0) {
            setMessage(qty(R.plurals.vm_reconcile_gap, gap, gap))
        }
    }

    private var userTouchedEngine = false

    /** 批H：带序号消息（同文本连发也能弹 Snackbar） */
    private fun setMessage(text: String) {
        _state.update { it.copy(message = text, msgSeq = it.msgSeq + 1) }
    }

    /** 0.35.1（批丁 D6c）：启动时把规则目录里旧的 <receiver> 规则块改名（见 DisableEngine.migrateLegacyReceiverRules）。
     *  写锁内执行，与手动写入、自动重应用串行；失败只记日志，不影响使用。 */
    private fun migrateLegacyReceiverRules() {
        viewModelScope.launch {
            runCatching {
                OpCoordinator.write { withContext(Dispatchers.IO) { engine.migrateLegacyReceiverRules() } }
            }.fold(
                onSuccess = { r ->
                    Log.i("SdkPruner", "ifw receiver-rule migration: ${r.getOrDefault(-1)} file(s) rewritten" +
                        (r.exceptionOrNull()?.let { " (failed: ${it.message})" } ?: ""))
                },
                onFailure = { Log.w("SdkPruner", "ifw receiver-rule migration failed", it) },
            )
        }
    }

    /** 0.35.1（批丁 D5）：同一条消息只弹一次。列表页随页签切换销毁重建，此前回到首页会把状态里
     *  还留着的消息（扫描失败、对账差额）再弹一遍。领取即记已弹；返回 false = 这一条弹过了。 */
    private var claimedMsgSeq = -1
    fun claimMessage(seq: Int): Boolean {
        if (seq == claimedMsgSeq) return false
        claimedMsgSeq = seq
        return true
    }

    /** 批H：操作级 busy 包装——finally 保底清零（异常不再永久卡死全 UI） */
    private suspend fun <T> withBusy(op: String, locked: Boolean = false, block: suspend () -> T): T =
        try {
            _state.update { it.copy(busyOp = op) }
            if (locked) {
                // 批Z2（架构评审 A4）：写操作走 OpCoordinator 全局写锁——与 AutoReapply/
                // 声明写入共锁串行；locked=false 的读类操作（订阅刷新）不占锁
                OpCoordinator.write { withContext(Dispatchers.IO) { block() } }
            } else {
                withContext(Dispatchers.IO) { block() }
            }
        } finally {
            _state.update { it.copy(busyOp = null) }
        }

    /** 批Y2（第五轮审查 R5-15）：备份开启时的快照结果——null=未开启；true/false=成功/失败。
     *  失败不再 getOrNull 吞掉（原实现快照创建失败时应用照常执行且无任何提示）。 */
    private suspend fun snapshotIfEnabled(): Boolean? =
        if (_state.value.backupEnabled) engine.backup(_state.value.backupKeep).isSuccess else null

    private fun backupSuffix(taken: Boolean?): String = when (taken) {
        null -> ""
        true -> appCtx.getString(R.string.vm_apply_backup)
        false -> appCtx.getString(R.string.vm_apply_backup_failed)
    }

    /** 批Y5（第五轮审查 R5-11）：失败原因本地化——原始串仍在结果明细里供排障。
     *  0.32.1（第六轮审查 R6-03）：整应用恢复/备份恢复失败不产生结果明细——未分类的原始原因
     *  写日志并附在文案后（此前只显示"未知错误（详情见结果明细）"，明细并不存在） */
    private fun failureText(raw: String?): String {
        val kind = io.github.deserthouse.prunoid.core.engine.EngineErrorKind.classify(raw)
        if (kind == io.github.deserthouse.prunoid.core.engine.EngineErrorKind.UNKNOWN) {
            Log.w("SdkPruner", "unclassified failure: $raw")
            if (!raw.isNullOrBlank()) return appCtx.getString(R.string.err_unknown_with_detail, raw.take(200))
        }
        return if (kind == io.github.deserthouse.prunoid.core.engine.EngineErrorKind.HTTP)
            appCtx.getString(R.string.err_http, io.github.deserthouse.prunoid.core.engine.EngineErrorKind.httpCode(raw) ?: "?")
        else appCtx.getString(kind.res)
    }

    /** 批Y7（第五轮审查 R5-19）：账本写入失败不得使应用崩溃——引擎写入可能已经生效，
     *  调用方据此给出"变更已在设备上生效但未记入账本"的明确提示。返回 null=成功。 */
    private fun ledgerWrite(block: () -> Unit): Throwable? = runCatching(block).exceptionOrNull()

    private val ledgerFailedNote: String
        get() = appCtx.getString(R.string.vm_ledger_write_failed)

    /** 批己 J5：计数文案按数量取单复数（中文只有 other；英文分 one/other）。[n] 既是数量也是第一个格式参数 */
    private fun qty(id: Int, n: Int, vararg args: Any): String = appCtx.resources.getQuantityString(id, n, *args)

    /** 0.32.1：应用路径的账本写失败——撤销本次刚写入的变更（设备与账本保持一致）并如实报告。
     *  此前提示"变更已生效但未记账，请重试"；pm 引擎下重试会把上一次未记账的禁用当成
     *  "原本已禁用"（写入前现场读分不清来源），之后整应用恢复会跳过它并声称非本工具设置。
     *  0.33.1：PM 撤销按写入前状态逐项还原（[pmUndo]）；写入前状态未知（null）时不动 pm——
     *  分不清哪些是外部既有禁用，宁可报告"撤销未完成"也不贸然启用。 */
    private suspend fun ledgerFailedAndUndone(
        pkg: String, eng: Engine, ifwBefore: String, pmUndo: List<PmStateSnapshot.Action>?,
        ruleIds: Set<String>,
    ): String {
        var pmLeft = 0
        val undone = when (eng) {
            Engine.IFW -> engine.rollbackIfw(pkg, ifwBefore)
            Engine.PM -> if (pmUndo == null) {
                pmLeft = 1
                false
            } else {
                val rc = engine.restorePmPerItem(pkg, pmUndo)
                pmLeft = maxOf(1, pmUndo.size - rc.count { it.second })
                rc.size == pmUndo.size && rc.all { it.second }
            }
        }
        val msg = ledgerUndoneText(undone, eng, pmLeft)
        Log.w("SdkPruner", "apply: ledger write failed, rollback ${if (undone) "done" else "INCOMPLETE"} engine=$eng")
        // 结果卡同步改判为失败（上面记的是引擎写入成功）
        opCenter.record(
            OperationKind.APPLY, pkg,
            listOf(OperationItem("ledger", false, if (undone) BulkPlanExecutor.ROLLED_BACK else BulkPlanExecutor.ROLLBACK_INCOMPLETE)),
            msg, retryRuleIds = ruleIds,
        )
        return msg
    }

    /** 0.35.1（外部审查 PR02，证据帧 G23）：账本写失败后的终态文案。撤销成功说“未应用”；撤销不完整
     *  点名仍受影响的对象（IFW=规则文件里的条目，pm=没能还原的组件数）。不再把说明接在
     *  “N 条已应用”后面——那句是撤销之前的事，拼在一起让人先读到相反结论。 */
    private fun ledgerUndoneText(undone: Boolean, eng: Engine, affected: Int): String =
        if (undone) appCtx.getString(R.string.vm_apply_undone) else {
            val obj = if (eng == Engine.IFW) appCtx.getString(R.string.vm_undo_object_ifw)
            else qty(R.plurals.vm_undo_object_pm, maxOf(affected, 1), maxOf(affected, 1))
            appCtx.getString(R.string.vm_apply_undo_incomplete, obj)
        }

    /** 0.32.1：操作结果统一落一条日志——发版冒烟门禁按它断言界面提示的实际文本
     *  （Snackbar 文本不进无障碍树，截图判读不可自动化；日志是同一字符串的确定性出口） */
    private fun report(op: String, msg: String) {
        Log.i("SdkPruner", "op-result: $op | $msg")
    }

    /** 批N：root 类操作统一闸门——非 ROOT 模式一律拒绝（UI 层已禁灰，此处安全兜底） */
    private fun rootGate(): Boolean =
        _state.value.workMode.id == io.github.deserthouse.prunoid.core.engine.WorkModeId.ROOT &&
            _state.value.rootGranted

    /** 批BB RV-09：账本损坏时拒绝普通写（覆盖即销毁恢复依据）；恢复区提供显式重置 */
    private fun ledgerCorrupted(): Boolean = applied.corrupted

    fun setWorkMode(tag: String) { viewModelScope.launch { settings.setWorkMode(tag) } }
    fun setReapplyMode(tag: String) { viewModelScope.launch { settings.setReapplyMode(tag) } }
    fun setBackupEnabled(on: Boolean) { viewModelScope.launch { settings.setBackupEnabled(on) } }

    /** 批X3（审查 R10/PN-02）：守护服务与三元组同步（幂等——重复 start/startForegroundService 无害）。
     *  批己 J1（外部审查 PR06）：服务的启停只经这里——设置流每次发射都按 [GuardPolicy.shouldRun] 判一次。 */
    private var guardRunning: Boolean? = null
    private fun syncGuardService(shouldRun: Boolean) {
        if (guardRunning == shouldRun) return
        guardRunning = shouldRun
        val app = getApplication<Application>()
        if (shouldRun) {
            app.startForegroundService(Intent(app, RuleGuardService::class.java))
        } else {
            app.stopService(Intent(app, RuleGuardService::class.java))
        }
    }

    // ── 彩蛋（对齐 OptIcon）：tap 计数仅存内存，解锁持久化 ──
    private var aboutTapCount = 0

    /** [onMessage] 接收爪印计数与解锁提示，由关于页自己的提示条显示。
     *  此前消息发进状态通道（setMessage），而设置页不显示这个通道——点卡片时关于页毫无反馈，
     *  退回应用列表后才在那里弹出来（0.7.0 起如此，2026-12-13 批乙上机连拍坐实）。 */
    fun onAboutCardTapped(onMessage: (String) -> Unit) {
        if (_state.value.easter.unlocked) {
            _state.update { it.copy(easter = it.easter.copy(expanded = !it.easter.expanded)) }
            return
        }
        aboutTapCount++
        if (aboutTapCount < 7) {
            onMessage("🐾".repeat(aboutTapCount))
            return
        }
        aboutTapCount = 0
        viewModelScope.launch {
            settings.setEasterUnlocked(true)
            _state.update { it.copy(easter = it.easter.copy(unlocked = true, expanded = true)) }
            onMessage("🐺")
        }
    }

    /** 批I：手动语言（"" = 跟随系统）；落盘完成后 UI 再 recreate，避免竞态读旧值 */
    /** 批I：跨应用统一禁用某 SDK——执行确认时冻结的 RuleActionPlan。
     *  批Q1（B01）：计划显式传入——不再用全量 apps 重算（原缺陷：确认"当前筛选"后执行扩回全部命中）、
     *  按计划 engine 分派（原固定走 IFW 致 PM 计划 provider 目标零写入仍报成功）、账本记实际 engine。
     *  锁内仅做安全/代次复核，不重排目标集；plan.rulesGeneration 与当前不符 → 拒绝并要求重新审阅。
     *  批Q4（B04）：凡通过前置检查的提交必产终态 Operation（含全失败）；全失败不再误报"无目标"。
     *  回执契约：执行路径返回 ""（结果经 OperationCenter 呈现，UI 不二次展示）；前置拒绝返回原因文本。 */
    fun disableSdkEverywhere(plan: RuleActionPlan, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = withBusy("everywhere", locked = true) {
                if (!rootGate()) return@withBusy appCtx.getString(R.string.vm_need_root)
                if (ledgerCorrupted()) return@withBusy appCtx.getString(R.string.vm_ledger_corrupted)
                val rule = rules.rule(plan.ruleId) ?: return@withBusy appCtx.getString(R.string.vm_no_targets)
                if (plan.rulesGeneration != rulesGeneration) {
                    return@withBusy appCtx.getString(R.string.vm_plan_stale)
                }
                val targets = plan.eligible
                if (targets.isEmpty()) return@withBusy appCtx.getString(R.string.vm_no_targets)
                val backup = snapshotIfEnabled()
                val isPm = plan.engine == Engine.PM
                // 批T1（C01）+0.33.1：写前现场（写锁内一致）。PM=各包组件的完整启停状态——外部已禁用的
                // 入账本 preExisting（恢复不误启用，对齐详情路径批Z3/RV-01），其余记下写入前状态（恢复回原状）；
                // IFW=规则文件原文。两份现场同时是账本写失败时撤销本次变更的依据（0.33.1，对齐单应用路径）。
                val pmBefore = if (isPm) {
                    plan.eligible.associate { it.packageName to engine.readPmStates(it.packageName) }
                } else emptyMap<String, Map<String, String>?>()
                val ifwBefore = if (isPm) emptyMap()
                else plan.eligible.associate { it.packageName to engine.readIfwFile(it.packageName) }
                val exec = BulkPlanExecutor.execute(
                    plan,
                    applyIfw = { pkg, byType -> engine.applyIfw(pkg, byType) },
                    // 批T2（C02）：PM 逐项执行——回执/账本只认实际成功组件
                    applyPm = { pkg, comps -> engine.applyPmPerItem(pkg, comps) },
                )
                // 批X2（R04）+批Q1+批T1/T2：按实际 engine 记账；只记实际成功组件集；
                // PM 部分成功包也入账（有真实写入必须可恢复），preExisting=外部既有禁用。
                // 0.35.1（PR01）：IFW 桶也记归属——取本引擎的桶
                val ownedBuckets = plan.eligible.associate { it.packageName to applied.get(it.packageName)?.bucket(exec.engine.name) }
                // 0.33.1：逐包记账；写失败的包记入 unrecorded，随后撤销它们的设备变更
                val unrecorded = mutableListOf<BulkPlanExecutor.TargetResult>()
                plan.eligible.zip(exec.items).forEach { (pa, res) ->
                    if (res.okComponents.isNotEmpty()) {
                        val okSet = res.okComponents.toSet()
                        var preList: List<String> = emptyList()
                        var prevState: Map<String, String>? = null
                        if (isPm) {
                            RestoreAccounting.pmOwnership(
                                res.okComponents,
                                pmBefore[pa.packageName],
                                ownedBuckets[pa.packageName]?.components.orEmpty().toSet(),
                            )?.let { preList = it.preExisting; prevState = it.prevState }
                        } else {
                            // 0.35.1（PR01）：写前原文里已有的条目不是本次新增（本桶早已负责的除外——
                            // 它们是本工具早先写的），恢复时不移除
                            preList = RestoreAccounting.ifwPreExisting(
                                IfwRuleFile.parse(ifwBefore[pa.packageName].orEmpty())?.componentsOf(pa.packageName).orEmpty(),
                                RestoreAccounting.ifwOwned(ownedBuckets[pa.packageName]),
                            )
                        }
                        val err = ledgerWrite {
                            applied.recordMerge(
                                pa.packageName, exec.engine.name,
                                res.okComponents,
                                pa.byType.entries.flatMap { (t, cs) -> cs.map { it to t } }
                                    .filter { it.first in okSet }.toMap(),
                                addedRuleIds = setOf(plan.ruleId),
                                preExisting = preList,
                                prevState = prevState,
                            )
                        }
                        if (err != null) {
                            Log.w("SdkPruner", "bulk: ledger write failed for ${pa.packageName}: $err")
                            unrecorded += res
                        }
                    }
                }
                val bulkItems = exec.items.map { BulkPlanExecutor.resultItem(it) }
                val recorded = exec.items.count { it.okComponents.isNotEmpty() } - unrecorded.size
                val recordedComps = exec.items
                    .filter { it.okComponents.isNotEmpty() && unrecorded.none { u -> u.pkg == it.pkg } }
                    .sumOf { it.okComponents.size }
                if (unrecorded.isNotEmpty()) {
                    // 0.33.1：未记账的包撤销本次变更，不留"设备已改、账本无记录"的孤儿规则——重试时
                    // 写前现场读分不清来源，会把它们记成"原本已禁用"，之后恢复会跳过并声称非本工具设置。
                    // 已记账的包保留（设备与账本一致）；撤销没成功的包如实列出
                    val undo = BulkPlanExecutor.undoUnrecorded(
                        exec.engine, unrecorded, ifwBefore, pmBefore,
                        rollbackIfw = { pkg, before -> engine.rollbackIfw(pkg, before) },
                        restorePm = { pkg, acts -> engine.restorePmPerItem(pkg, acts) },
                    )
                    Log.w("SdkPruner", "bulk: ledger write failed, rolled back ${undo.undone} of ${unrecorded.size} unrecorded package(s), engine=${exec.engine}")
                    val msg = (if (undo.leftover.isEmpty()) {
                        if (recorded == 0) qty(R.plurals.vm_bulk_rolled_back, undo.undone, undo.undone)
                        else qty(R.plurals.vm_bulk_rolled_back_partial, undo.undone, undo.undone, recorded)
                    } else qty(
                        R.plurals.vm_bulk_rollback_incomplete, undo.leftover.size,
                        undo.leftover.size, undo.leftover.joinToString(", "), undo.undone
                    )) + backupSuffix(backup)
                    // 0.35.1（PR03）：回读范围 = 实际动过的包（已记账的 + 撤销掉的 + 撤销未完成的）
                    refreshAfterWrite(exec.touched)
                    report("sdk-everywhere", msg)
                    opCenter.record(
                        OperationKind.DISABLE_EVERYWHERE, plan.ruleId,
                        exec.items.map { res ->
                            undo.detail[res.pkg]?.let { OperationItem(res.pkg, false, it) }
                                ?: BulkPlanExecutor.resultItem(res)
                        },
                        msg,
                        planId = plan.planId,
                        // 0.35.1（PR03 / R3.4）：净保留的写入数——已记账的包里实际写入的组件；
                        // 有真实写入就不判“失败”（与普通分支同一口径）
                        compWritten = recordedComps,
                        compFailed = targets.sumOf { it.componentCount } - recordedComps,
                    )
                    return@withBusy ""
                }
                // 批Q4（B04）+批T2 收尾：真全失败=零成功包且零写入；有部分成功包（compWritten>0）
                // 不再误报"全部写入失败"（AVD 实证 46/51 曾被误分类）——照常记账+回读，消息用部分文案
                if (exec.ok == 0 && exec.compWritten == 0) {
                    opCenter.record(
                        OperationKind.DISABLE_EVERYWHERE, plan.ruleId,
                        bulkItems,
                        qty(R.plurals.vm_sdk_everywhere_fail, targets.size, rule.name, targets.size) + backupSuffix(backup),
                        planId = plan.planId,
                    )
                    return@withBusy ""
                }
                // 批G：批量写入后统一重读现场
                refreshAfterWrite(exec.touched)
                // 批HH1（S2）：批量结果记入 Operation——逐 app 条目（协议贯通，管理页结果行消费）
                // 批己 J5：英文按数量分单复数——一句里有两个计数的拆成几段资源，中文拼起来与原文一致
                val doneMsg = (if (exec.ok == targets.size)
                    qty(R.plurals.everywhere_ok_apps, targets.size, rule.name, exec.ok, targets.size) +
                        qty(R.plurals.everywhere_ok_comps, exec.compWritten, exec.compWritten)
                else
                    qty(
                        R.plurals.everywhere_partial_comps, exec.compWritten, rule.name, exec.compWritten,
                        targets.sumOf { it.componentCount } - exec.compWritten
                    ) + qty(R.plurals.everywhere_partial_apps, exec.touched.size, exec.touched.size) +
                        appCtx.getString(R.string.everywhere_partial_tail)) + backupSuffix(backup)
                report("sdk-everywhere", doneMsg)
                val planned = targets.sumOf { it.componentCount }
                opCenter.record(
                    OperationKind.DISABLE_EVERYWHERE, plan.ruleId,
                    bulkItems,
                    doneMsg,
                    planId = plan.planId,
                    // 批甲 A3：条目按应用计，组件级计数单独带——有写入即 PARTIAL，标题报"已写入 N 个组件"
                    compWritten = exec.compWritten,
                    compFailed = planned - exec.compWritten,
                )
                ""
            }
            onDone(msg)
        }
    }

    /** 批G：批量写入后重读这些包的现场，并发布账本快照（统计/详情立即一致）。
     *  0.35.1（批丁 D3 / 外部审查 PR03）改为写后统一回读：账本、现场、IFW 总数一起刷新，范围是本次
     *  实际动过的包（写入、撤销、撤销未完成的并集）。此前各写分支各刷各的——批量混合回滚只刷
     *  撤销未完成的包（成功包停留在操作前的数字），多个分支不读 IFW 总数。现场没读到的包从
     *  liveDisabled 里摘掉（界面按“未加载”显示），不拿旧值或空集冒充核实结果。 */
    private suspend fun refreshAfterWrite(pkgs: Collection<String>) {
        val touched = pkgs.distinct()
        runCatching {
            val live = if (touched.isEmpty()) null else engine.readLiveDisabledStrict(touched)
            _state.update { st ->
                st.copy(
                    liveDisabled = if (live == null) st.liveDisabled - touched.toSet()
                    else (st.liveDisabled - live.pkgs.keys) + live.pkgs.mapNotNull { (k, v) -> v?.let { k to it } }.toMap(),
                    ifwTotal = live?.total ?: st.ifwTotal,
                )
            }
        }.onFailure {
            Log.w("SdkPruner", "post-write reread failed for ${touched.size} package(s)", it)
            _state.update { st -> st.copy(liveDisabled = st.liveDisabled - touched.toSet()) }
        }
        runCatching {
            _state.update { it.copy(applied = applied.all(), ledgerCorrupted = applied.corrupted) }
        }.onFailure { Log.w("SdkPruner", "post-write ledger reread failed", it) }
    }

    /** 批库链修复③：per-app × 单 SDK 粒度开关（库页档案卡行开关专用）。
     *  0.35.1（批丁 D1–D3 / 外部审查 PR01、PR02）：两个方向都走与详情页常规应用同一套
     *  “写前记录 → 执行 → 记账 → 失败撤销 → 回读 → 唯一终态”。
     *  - 开：先留规则文件原文、按设置留备份；账本写失败就把文件写回原文，不留没有恢复记录的规则。
     *  - 关：只动账本里可证由本工具新增的条目（RestoreAccounting.ifwOwned）——扫描命中的组件在现场
     *    被禁用，不等于本工具写的（可能是别的工具写在同名规则文件里）；没有记录的条目不交给引擎。 */
    fun setSdkForApp(pkg: String, ruleId: String, on: Boolean, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = withBusy(if (on) "sdk-on" else "sdk-off", locked = true) {
                if (!rootGate()) return@withBusy appCtx.getString(R.string.vm_need_root)
                if (ledgerCorrupted()) return@withBusy appCtx.getString(R.string.vm_ledger_corrupted)
                val app = _state.value.apps.firstOrNull { it.packageName == pkg }
                    ?: return@withBusy appCtx.getString(R.string.vm_no_targets)
                val hit = app.matchedSdks.firstOrNull { it.ruleId == ruleId }
                    ?: return@withBusy appCtx.getString(R.string.vm_no_targets)
                val prev = applied.get(pkg)
                if (on) {
                    // 批Y2（架构评审 C3）：native/provider 一并剔除——记账与写入同源（原记账含 provider）
                    val byType: Map<String, List<String>> = hit.componentTypes.entries
                        .groupBy({ it.value }, { it.key })
                        .filterKeys { it != "provider" && it != "native" }
                    if (byType.isEmpty()) return@withBusy appCtx.getString(R.string.vm_no_targets)
                    val comps = byType.values.flatten().distinct()
                    val types = byType.entries.flatMap { (t, cs) -> cs.map { it to t } }.toMap()
                    val backup = snapshotIfEnabled()
                    // 写前记录：规则文件原文（撤销依据）。读不出来时引擎会拒绝写入，撤销也就无从发生
                    val before = engine.readIfwFile(pkg)
                    val r = engine.applyIfwTracked(pkg, byType)
                    if (r.isFailure) {
                        val m = failureText(r.exceptionOrNull()?.message)
                        opCenter.record(
                            OperationKind.SET_SDK_FOR_APP, pkg,
                            listOf(OperationItem("ifw-file", false, r.exceptionOrNull()?.message?.take(120) ?: OpReason.IFW_WRITE_FAILED)),
                            m,
                        )
                        return@withBusy m
                    }
                    // 写入前已在规则文件里的条目不是本次新增；本桶早已负责的除外（那是本工具早先写的）
                    val pre = RestoreAccounting.ifwPreExisting(r.getOrThrow().presentBefore, RestoreAccounting.ifwOwned(prev?.ifw))
                    val err = ledgerWrite {
                        applied.recordMerge(pkg, Engine.IFW.name, comps, types, addedRuleIds = setOf(ruleId), preExisting = pre)
                    }
                    if (err != null) {
                        // 账本写失败：规则文件写回原文（写入前没有文件 = 删掉），设备不留未记账的规则
                        val undone = engine.rollbackIfw(pkg, before)
                        Log.w("SdkPruner", "sdk-on: ledger write failed, rollback ${if (undone) "done" else "INCOMPLETE"}")
                        val m = ledgerUndoneText(undone, Engine.IFW, comps.size)
                        opCenter.record(
                            OperationKind.SET_SDK_FOR_APP, pkg,
                            listOf(OperationItem("ifw-file", false, if (undone) BulkPlanExecutor.ROLLED_BACK else BulkPlanExecutor.ROLLBACK_INCOMPLETE)),
                            m,
                        )
                        refreshAfterWrite(listOf(pkg))
                        return@withBusy m
                    }
                    // 批HH1（S5）：on 成功也记 Operation（与 off 对称，结果卡可见）；界面保持静默成功
                    opCenter.record(
                        OperationKind.SET_SDK_FOR_APP, pkg,
                        comps.map { OperationItem(it, true, "") },
                        qty(R.plurals.vm_sdk_on_ok, comps.size, comps.size) + backupSuffix(backup),
                    )
                    refreshAfterWrite(listOf(pkg))
                    return@withBusy ""
                }
                // off：只动账本可证归属的条目。
                // 批BB RV-03：共用恢复所有权推导——
                //   ① PM 只撤本桶实际负责且非 preExisting 的部分（仅 IFW 管理时不动 PM）；
                //   ② 共享命中被其他 SDK 仍引用时保留（关闭 A 不破坏 B）；
                //   ③ 移除的组件按桶过滤后整体替换。
                val removed = hit.matchedComponents.toSet()
                val retainedByOthers = hit.matchedComponents.filter { c ->
                    app.matchedSdks.any { o -> o.ruleId != ruleId && o.matchedComponents.contains(c) }
                }.toSet()
                val removedEffective = removed - retainedByOthers
                // 批J4：共享所有权关闭——组件仍被其它 SDK 规则引用（批BB RV-03 语义②保留为
                // 正确行为），但全共享时走静默，用户视角形似开关失灵（heytap 双规则共罩实测）。
                // 就地点名仍引用的规则；设备侧本就无差异，不再空跑引擎与账本改写
                if (removedEffective.isEmpty() && removed.isNotEmpty()) {
                    val sharers = app.matchedSdks
                        .filter { o -> o.ruleId != ruleId && o.matchedComponents.any { it in removed } }
                    if (sharers.isNotEmpty()) {
                        return@withBusy qty(
                            R.plurals.sdk_off_shared, removed.size, removed.size, sharers.first().name
                        )
                    }
                }
                val pmBucket = prev?.pm
                val pmTargets = removedEffective.filter { c ->
                    pmBucket?.components?.contains(c) == true && c !in pmBucket.preExisting.toSet()
                }
                // 0.35.1（PR01）：IFW 只把账本里可证由本工具新增的条目交给引擎
                val ifwOwned = RestoreAccounting.ifwOwned(prev?.ifw)
                val ifwRemove = removedEffective.filter { it in ifwOwned }
                // 批FF-B1①：pm enable 逐项执行（失败明细进 Operation）；账本语义保持原子——
                // 任一失败=整体失败不删账本（保留重试依据，批X2 RV 语义）
                // 0.33.1：按写入前状态还原（默认态回默认态、显式启用回启用；旧账本无记录=启用）
                val perItem = engine.restorePmPerItem(
                    pkg, RestoreAccounting.restoreActions(pkg, pmBucket?.prevState, pmTargets)
                )
                if (perItem.isNotEmpty()) {
                    opCenter.record(
                        OperationKind.SET_SDK_FOR_APP, pkg,
                        perItem.map { (c, ok) -> OperationItem(c, ok, if (ok) "" else OpReason.PM_RESTORE_FAILED) },
                        "",
                    )
                }
                val r2 = engine.removeIfwTracked(pkg, ifwRemove.toSet())
                // 批W1（M01/P1）：恢复失败不再 check 崩溃（withBusy 仅 finally，check 异常
                // 直接炸出 launch）——按实际成功集撤账，失败组件保持禁用并保留恢复依据（可重试）。
                // 账本替换语义保持：双桶全空自动删除（修 R04-b 复活问题）。
                // 0.32.1（第六轮审查 R6-02）：记账算术在 RestoreAccounting.sdkOff（纯函数，表驱动单测）
                val acct = RestoreAccounting.sdkOff(
                    RestoreAccounting.SdkOffInput(ifwRemove, ifwOwned, pmTargets, perItem, r2.isSuccess)
                )
                val ifwOk = r2.isSuccess
                val ownedTargets = acct.ownedTargets
                val restoredOwned = acct.restoredOwned
                val failedCount = acct.failedCount
                // 所在规则块带条件、没能移除的条目（引擎回执）
                val conditional = r2.getOrNull()?.skipped.orEmpty()
                val conditionalNote = if (conditional.isEmpty()) "" else
                    qty(R.plurals.sdk_off_conditional_kept, conditional.size, conditional.size)
                if (acct.allFailed) {
                    // 真全失败：账本原样保留（恢复依据不丢），终态 Operation 如实呈现
                    if (perItem.isNotEmpty()) {
                        opCenter.record(
                            OperationKind.SET_SDK_FOR_APP, pkg,
                            perItem.map { (c, ok) -> OperationItem(c, ok, if (ok) "" else OpReason.PM_RESTORE_FAILED) } +
                                OperationItem("ifw", r2.isSuccess, if (r2.isSuccess) "" else OpReason.IFW_REMOVE_FAILED),
                            qty(R.plurals.sdk_off_restore_failed, ownedTargets.size, ownedTargets.size),
                        )
                    } else if (!r2.isSuccess) {
                        opCenter.record(
                            OperationKind.SET_SDK_FOR_APP, pkg,
                            listOf(OperationItem("ifw", false, OpReason.IFW_REMOVE_FAILED)),
                            qty(R.plurals.sdk_off_restore_failed, ownedTargets.size, ownedTargets.size),
                        )
                    }
                    refreshAfterWrite(listOf(pkg))
                    return@withBusy qty(R.plurals.sdk_off_restore_failed, ownedTargets.size, ownedTargets.size)
                }
                if (ledgerWrite {
                        applied.replaceBuckets(
                            pkg,
                            ifw = RestoreAccounting.minusBucket(prev?.ifw, acct.ifwRestored, ruleId),
                            pm = RestoreAccounting.minusBucket(prev?.pm, acct.pmRestored, ruleId),
                            fallbackRuleIds = prev?.ruleIds.orEmpty() - ruleId
                        )
                    } != null) {
                    refreshAfterWrite(listOf(pkg))
                    return@withBusy ledgerFailedNote.trim()   // 批己：说明以空格开头（拼在结果后面用），单独成句时去掉
                }
                if (failedCount > 0) {
                    // 批W1：部分恢复——失败组件保持禁用并入可重试明细
                    val failItems = perItem.filter { !it.second }.map { (c, _) ->
                        OperationItem(c, false, OpReason.PM_RESTORE_FAILED)
                    } + listOfNotNull(
                        if (!ifwOk) OperationItem("ifw", false, OpReason.IFW_REMOVE_FAILED) else null
                    )
                    if (failItems.isNotEmpty()) {
                        opCenter.record(
                            OperationKind.SET_SDK_FOR_APP, pkg,
                            failItems,
                            appCtx.getString(R.string.sdk_off_restore_partial, restoredOwned, failedCount),
                        )
                    }
                    refreshAfterWrite(listOf(pkg))
                    return@withBusy appCtx.getString(
                        R.string.sdk_off_restore_partial, restoredOwned, failedCount
                    ) + conditionalNote
                }
                refreshAfterWrite(listOf(pkg))
                // 批FF1（七审 AV09）：off 的就地解释——恢复了多少本工具写入的、多少不是本工具写的或仍被
                // 其他规则引用而保留（所有权保护不误读为开关失灵）。0.35.1：账本没有记录的现场条目
                // 单独点名（它们可能是别的工具写在同名规则文件里的）；现场没读到时按仍在禁用提示。
                val liveSet = _state.value.liveDisabled[pkg]
                fun isLive(c: String) = liveSet?.any { l -> l == c || l == "$pkg/$c" } ?: true
                val notOurs = removedEffective.count { it !in ifwOwned && it !in pmTargets && isLive(it) }
                val keptShared = hit.matchedComponents.count { it !in removedEffective && isLive(it) }
                when {
                    restoredOwned == 0 && notOurs > 0 ->
                        qty(R.plurals.sdk_off_no_ownership, notOurs, notOurs) + conditionalNote
                    restoredOwned > 0 && notOurs + keptShared > 0 ->
                        qty(R.plurals.sdk_off_partial, restoredOwned, restoredOwned, notOurs + keptShared) + conditionalNote
                    restoredOwned > 0 -> qty(R.plurals.sdk_off_full, restoredOwned, restoredOwned) + conditionalNote
                    else -> conditionalNote
                }
            }
            // 0.35.1：开启路径也落 op-result（与关闭对称）——账本写失败撤销后的提示靠它断言
            if (msg.isNotBlank()) { report(if (on) "sdk-on" else "sdk-off", msg); onDone(msg) }
        }
    }

    /** 档案卡开关状态：该 app 现场禁用集与该 SDK 命中组件有交集 = on。
     *  批EE5（六审 B05）：三态——live 未加载=null（UI 据此中性禁用，不再伪装"未禁用"）；无命中=false */
    fun sdkEnabledFor(app: ScannedApp, ruleId: String): Boolean? {
        val hit = app.matchedSdks.firstOrNull { it.ruleId == ruleId } ?: return false
        val live = _state.value.liveDisabled[app.packageName] ?: return null
        return hit.matchedComponents.any { c -> live.any { it == c || it == app.packageName + "/" + c } }
    }

    /** 批L4：禁用勾选的未识别组件（IFW 按类型分组；记 applied 供恢复）。
     *  批Y1（架构评审 C2）：结构化回调——拒绝/失败返回 (false, msg)，仅成功 (true, msg)；UI 据此保留/清空选择。
     *  0.35.1（批丁 D2 / 外部审查 PR02）：并入与常规应用相同的流程——留规则文件原文、按设置留备份；
     *  账本写失败时把文件写回原文并返回失败（UI 保留勾选），不再在成功语句后面附一句失败提示。 */
    fun disableUnmatched(pkg: String, byType: Map<String, List<String>>, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val (ok, msg) = withBusy("unmatched", locked = true) {
                if (!rootGate()) return@withBusy Pair(false, appCtx.getString(R.string.vm_need_root))
                if (ledgerCorrupted()) return@withBusy Pair(false, appCtx.getString(R.string.vm_ledger_corrupted))
                if (DisableEngine.isForbidden(pkg)) return@withBusy Pair(false, appCtx.getString(R.string.vm_forbidden))
                // 批Y2（架构评审 C3）：IFW 不支持 provider——执行/记账/回执同源过滤
                val eff = byType.filterKeys { it != "provider" }
                val comps = eff.values.flatten().distinct()
                if (comps.isEmpty()) return@withBusy Pair(false, appCtx.getString(R.string.vm_no_targets))
                val backup = snapshotIfEnabled()
                val before = engine.readIfwFile(pkg)
                val r = engine.applyIfwTracked(pkg, eff)
                if (r.isFailure) {
                    val m = failureText(r.exceptionOrNull()?.message)
                    opCenter.record(
                        OperationKind.APPLY, pkg,
                        listOf(OperationItem("ifw-file", false, r.exceptionOrNull()?.message?.take(120) ?: OpReason.IFW_WRITE_FAILED)),
                        m,
                    )
                    return@withBusy Pair(false, m)
                }
                // 批E1/X2：合并语义；0.35.1（PR01）：写入前已在规则文件里的条目记为“原有”
                val types = eff.entries.flatMap { (t, cs) -> cs.map { it to t } }.toMap()
                val pre = RestoreAccounting.ifwPreExisting(
                    r.getOrThrow().presentBefore, RestoreAccounting.ifwOwned(applied.get(pkg)?.ifw),
                )
                val okText = appCtx.getString(R.string.vm_apply_ok, "IFW", r.getOrThrow().requested) + backupSuffix(backup)
                val err = ledgerWrite {
                    applied.recordMerge(pkg, Engine.IFW.name, comps, types, preExisting = pre)
                }
                if (err != null) {
                    // 账本写失败：规则文件写回原文，返回失败——不留“设备已改、账本无记录”的孤儿规则
                    Log.w("SdkPruner", "unmatched: ledger write failed: $err")
                    val undone = engine.rollbackIfw(pkg, before)
                    val m = ledgerUndoneText(undone, Engine.IFW, comps.size)
                    opCenter.record(
                        OperationKind.APPLY, pkg,
                        listOf(OperationItem("ledger", false, if (undone) BulkPlanExecutor.ROLLED_BACK else BulkPlanExecutor.ROLLBACK_INCOMPLETE)),
                        m,
                    )
                    refreshAfterWrite(listOf(pkg))
                    return@withBusy Pair(false, m)
                }
                opCenter.record(
                    OperationKind.APPLY, pkg,
                    comps.map { OperationItem(it, true, "") },
                    okText,
                )
                refreshAfterWrite(listOf(pkg))
                Pair(true, okText)
            }
            report("unmatched", "$ok | $msg")
            onDone(ok, msg)
        }
    }

    /** 批O：导出某 app 的组件清单 JSON（供规则仓研判；纯本地分享，零上传）。批V3：serialization 构造替代手写拼接 */
    fun exportComponentReport(pkg: String): String {
        val app = _state.value.apps.firstOrNull { it.packageName == pkg } ?: return ""
        val obj = buildJsonObject {
            put("app", app.label)
            put("package", app.packageName)
            put("reportedAt", java.time.Instant.now().toString())
            put("matched", buildJsonArray {
                app.matchedSdks.forEach { h ->
                    add(buildJsonObject {
                        put("rule", h.name)
                        put("components", JsonArray(h.matchedComponents.map { JsonPrimitive(it) }))
                    })
                }
            })
            put("unmatched", buildJsonArray {
                app.unmatched.forEach { g ->
                    add(buildJsonObject {
                        put("prefix", g.prefix)
                        put("count", g.count)
                        put("components", JsonArray(g.components.take(50).map { JsonPrimitive(it) }))
                    })
                }
            })
        }
        return obj.toString()
    }


    // 批BB RV-07：扫描任务序号——同代次反序完成时仅最新轮发布（含 icons/live 子任务）
    private var scanSeq = 0

    fun rescan() {
        viewModelScope.launch {
            val mySeq = ++scanSeq
            _state.update { it.copy(scanning = true) }
            // 批X4（审查 R08/PN-17）：扫描索引随每次重扫重建——订阅刷新后新规则当场生效
            scanner = Scanner(appCtx, rules.published)
            // 批Z4/批BB RV-07：捕获规则代次与快照——扫描期间重建则旧代次结果不回写
            val genAtStart = rules.generation
            val apps = try {
                withContext(Dispatchers.IO) {
                    val out = scanner.scanAll()
                    val snap = runCatching { rules.snapshot }.getOrNull()
                    _state.update {
                        it.copy(snapshotMeta = snap?.generatedAt?.take(10)?.orEmpty().let { d ->
                            if (d != null && snap != null) "$d · ${snap.sdks.size}" else ""
                        })
                    }
                    out
                }
            } catch (e: Exception) {
                android.util.Log.e("SdkPruner", "scan failed", e)
                _state.update { it.copy(scanning = false) }
                setMessage(appCtx.getString(R.string.vm_scan_failed, e.message ?: ""))
                return@launch
            }
            android.util.Log.d("SdkPruner", "scan done: ${apps.size} apps, ${apps.sumOf { it.matchedSdks.size }} hits")
            // 批Z4：扫描期间规则已重建 → 本轮结果为旧代次，丢弃不回写（避免旧索引结果覆盖新状态）
            if (rules.generation != genAtStart) {
                android.util.Log.d("SdkPruner", "scan discarded: rules generation changed during scan (${genAtStart} -> ${rules.generation})")
                _state.update { it.copy(scanning = false) }
                return@launch
            }
            if (mySeq != scanSeq) {
                // 批BB RV-07：同代次内已有更新一轮扫描——本轮不发布（防反序覆盖）
                android.util.Log.d("SdkPruner", "scan superseded by newer scan (seq $mySeq < $scanSeq)")
                return@launch
            }
            _state.update { it.copy(scanning = false, apps = apps, applied = withContext(Dispatchers.IO) { applied.all() }, ledgerCorrupted = applied.corrupted) }
            android.util.Log.d("SdkPruner", "ledgerSync: corrupted=${applied.corrupted}")
            // 图标后台预载（getApplicationIcon 是 binder 调用，100+ app 不能放组合期主线程）
            viewModelScope.launch(Dispatchers.IO) {
                val pm = getApplication<Application>().packageManager
                val icons = apps.associate { a ->
                    a.packageName to (runCatching { pm.getApplicationIcon(a.packageName) }.getOrNull())
                }.filterValues { it != null }.mapValues { it.value!! }
                if (mySeq == scanSeq) _state.update { it.copy(icons = icons) }
            }
            // 批G：读现场——仅命中 app（shell 合并单次调用），IFW+pm 两处
            viewModelScope.launch(Dispatchers.IO) {
                val targets = apps.filter { it.matchedSdks.isNotEmpty() }.map { it.packageName }
                val (live, total) = engine.readLiveDisabled(targets)
                if (mySeq == scanSeq) _state.update { it.copy(liveDisabled = live, ifwTotal = total) }
            }
        }
    }

    fun toggleShowSystem() {
        _state.update { it.copy(filters = it.filters.copy(showSystem = !it.filters.showSystem)) }
    }

    /** 批FF-B4 补（方案B S2c/D06）：一键清空全部筛选——列表空态的就地恢复动作（U02 模式） */
    fun clearFilters() {
        _state.update { it.copy(filters = ListFilters()) }
    }

    fun toggleHitsOnly() {
        _state.update { it.copy(filters = it.filters.copy(hitsOnly = !it.filters.hitsOnly)) }
    }

    // 批T8：列表筛选三件套的 VM 入口
    fun toggleListCat(c: String) {
        _state.update { it.copy(filters = it.filters.copy(catSel = if (c in it.filters.catSel) it.filters.catSel - c else it.filters.catSel + c)) }
    }

    fun toggleListSafety(s: Safety) {
        _state.update { it.copy(filters = it.filters.copy(safety = if (it.filters.safety == s) null else s)) }
    }

    fun toggleListAppliedOnly() {
        _state.update { it.copy(filters = it.filters.copy(appliedOnly = !it.filters.appliedOnly)) }
    }

    fun dismissGuide() {
        viewModelScope.launch { settings.setGuided() }
        _state.update { it.copy(guided = true) }
    }

    /** 库页搜索别名（批库链修复⑤）：规则规范名之外的组内别名文本 */
    fun aliasTextFor(name: String): String =
        rules.nameAliases[name]?.joinToString(" ") ?: ""

    /** 档案卡别名展示（批#11） */
    fun aliasesFor(name: String): String =
        rules.nameAliases[name]?.joinToString(" / ") ?: ""

    fun clearListFilters() {
        _state.update { it.copy(filters = ListFilters()) }
    }

    fun selectEngine(e: Engine) {
        userTouchedEngine = true
        _state.update { it.copy(engine = e) }
    }

    // ── 设置（设置页读写） ────────────────────────────────────────
    fun setDefaultEngine(name: String) {
        viewModelScope.launch {
            settings.setDefaultEngine(name)
            // 批X4（审查 PN-16）：只更新持久默认，不动详情页临时选择
            _state.update { it.copy(defaultEngine = Engine.entries.first { e -> e.name == name }) }
        }
    }

    /** 批己 J3（外部审查 PR08）：保存后读回——落盘值与要存的值一致才算保存，结果交给 [onDone]。
     *  此前界面点“保存”立刻显示“已保存”，不等写入。 */
    fun setBackupKeep(v: Int, onDone: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            val want = v.coerceIn(1, 99999)
            val ok = runCatching {
                settings.setBackupKeep(want)
                settings.settings.first().backupKeep == want
            }.getOrDefault(false)
            onDone?.invoke(ok)
        }
    }

    /** 自动重应用总开关。服务的启停不在这里做：设置落盘后设置流发射，[syncGuardService] 按三项条件判定
     *  （批己 J1，外部审查 PR06：此前一拨到开就无条件起服务，不看档位与工作模式，“打开时”档下
     *  会闪出一条常驻通知再被服务的自检停掉）。 */
    fun setAutoReapply(on: Boolean) {
        viewModelScope.launch { settings.setAutoReapply(on) }
    }

    // ── 多源订阅管理 ─────────────────────────────────────────────
    // 批G1：回调带 ok 位（UI 判成功不再解析消息文本）；消息一律此处资源化
    fun refreshSource(source: SettingsRepository.SubSource, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = withBusy("refresh") { rules.refreshSource(source.id, source.url) }
            if (result.ok) {
                settings.updateSourceFetched(source.id, java.time.Instant.now().toString())
                rescan()
            }
            val m = subResultMessage(result)
            report("source", "${result.ok} | $m")
            onDone(result.ok, m)
        }
    }

    // ── 添加规则源（批己 J2，外部审查 PR07）──────────────────────────────
    /** 添加规则源的表单。状态放在 VM 里并带身份（seq）：旋转不丢输入与“提交中”，每次打开都是新表单；
     *  一次提交的结果只作用于提交它的那张表单。此前错误跟着页面保留（关掉重开，空表单上还挂着上次的
     *  错误），提交中的请求回来时会把重新打开的对话框关掉。 */
    data class SourceForm(
        val seq: Int,
        val name: String = "",
        val url: String = "",
        val submitting: Boolean = false,
        val error: String? = null,
    )
    private var sourceFormSeq = 0
    private val _sourceForm = MutableStateFlow<SourceForm?>(null)
    val sourceForm: StateFlow<SourceForm?> = _sourceForm.asStateFlow()

    fun openSourceForm() { _sourceForm.value = SourceForm(seq = ++sourceFormSeq) }

    /** 关掉 [seq] 这一张；身份对不上（已经是关掉后重开的新表单）就不动 */
    fun closeSourceForm(seq: Int) {
        if (_sourceForm.value?.seq == seq) _sourceForm.value = null
    }

    /** 改输入——错误随之清掉（同一个错误再报一次时，界面上会重新显示） */
    fun editSourceForm(seq: Int, name: String? = null, url: String? = null) {
        _sourceForm.update { f ->
            f?.takeIf { it.seq == seq }?.copy(name = name ?: f.name, url = url ?: f.url, error = null)
        }
    }

    /** 提交。同一地址已有源（含官方源）时不新增第二条，改为刷新它、名称保留——此前按原文的哈希生成 id，
     *  同一个地址换个写法就是两条，移除时两条一起消失。 */
    fun submitSourceForm(onMessage: (String) -> Unit) {
        val f = _sourceForm.value ?: return
        if (f.submitting) return
        val norm = SourceUrl.normalize(f.url) ?: return
        _sourceForm.update { cur -> cur?.takeIf { it.seq == f.seq }?.copy(submitting = true, error = null) }
        viewModelScope.launch {
            val existing = _state.value.sources.firstOrNull { SourceUrl.normalize(it.url) == norm }
            val now = java.time.Instant.now().toString()
            val result = withBusy("addsource") {
                if (existing == null) rules.refreshSource(SourceUrl.idFor(f.url), f.url.trim())
                else rules.refreshSource(existing.id, existing.url)
            }
            val m = if (result.ok) {
                if (existing == null) {
                    val id = SourceUrl.idFor(f.url)
                    // 批N1 修复：规则集已在 refreshSource→rebuild 更新，这里直接写注册表并刷新 UI 态，
                    // 不等 settings collect 回流（collect 回调里 sourcesChanged 会再次 rescan，
                    // 与 refreshSource 内部的 rebuild 竞争曾致 ANR）
                    settings.setSources(
                        _state.value.sources + SettingsRepository.SubSource(
                            id = id,
                            name = f.name.trim().ifBlank { f.url.trim().substringAfter("//").substringBefore('/') },
                            url = f.url.trim(), lastFetched = now
                        )
                    )
                } else {
                    settings.updateSourceFetched(existing.id, now)
                }
                rescan()
                if (existing == null) subResultMessage(result)
                else appCtx.getString(R.string.vm_source_refreshed, existing.name)
            } else subResultMessage(result)
            report("source", "${result.ok} | $m")
            // 结果只回到提交它的那张表单：表单已关或已换了新的一张，就只走页面消息——不关别人的窗、
            // 不往别人的表单里写错误
            val cur = _sourceForm.value
            if (cur != null && cur.seq == f.seq) {
                if (result.ok) {
                    _sourceForm.value = null
                    onMessage(m)
                } else {
                    _sourceForm.update { it?.copy(submitting = false, error = m) }
                }
            } else onMessage(m)
        }
    }

    private fun subResultMessage(result: RuleSubscription.Result): String =
        if (result.ok) qty(
            R.plurals.vm_sub_ok, result.entries, result.entries,
            result.version.ifEmpty { appCtx.getString(R.string.unknown) }
        ) else appCtx.getString(R.string.vm_sub_fail, failureText(result.error))

    fun removeSource(source: SettingsRepository.SubSource, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            if (source.builtin) { onDone(false, appCtx.getString(R.string.vm_source_builtin)); return@launch }
            withContext(Dispatchers.IO) { rules.clearSourceCache(source.id) }
            settings.setSources(_state.value.sources.filterNot { it.id == source.id })
            onDone(true, appCtx.getString(R.string.vm_source_removed, source.name))
        }
    }


    fun allRules() = rules.allRules()

    fun ruleInfo(ruleId: String) = rules.rule(ruleId)

    // ── 备份与应急恢复 ────────────────────────────────────────────
    // 批R4（审计 P-6）：runBlocking 壳拆除改 suspend——组合期调用不再阻塞主线程
    /** 批X2（M07）：不再吞错——错误向上传播给 UI 错误态（原 getOrDefault(emptyList())
     *  使引擎抛出的真实失败伪装成 0 份空态，批U 三态 UI 的错误分支因此不可达）。 */
    suspend fun listBackups(): Result<List<String>> =
        withContext(Dispatchers.IO) { runCatching { engine.listBackups() } }

    fun restoreBackup(path: String, onDone: (String) -> Unit) {
        viewModelScope.launch {
            var ok = false
            // 批BB RV-05 + 批W3（M03）：恢复事务（引擎写回 + 账本同步）整体纳入
            // OpCoordinator 共锁——与手动 apply/自动重应用/clearIfw 串行，不再交错
            // （原注释声称"内部含共锁段"但引擎 restoreBackup 实际无锁；账本同步按实际
            // 成功范围执行，失败桶保留恢复依据）。引擎内不调 OpCoordinator，无重入风险。
            val msg = withBusy("backup", locked = false) {
                // 批X3（M04）：整机时点恢复=系统级写——命令边界复核（UI 父分区已 ROOT-only）
                if (!rootGate()) return@withBusy appCtx.getString(R.string.vm_need_root)
                OpCoordinator.write {
                    engine.restoreBackup(path).fold(
                        onSuccess = { report ->
                            ok = report.ifwOk
                            var ledgerFailed = false
                            if (report.ifwOk && ledgerWrite { applied.removeEngine(Engine.IFW.name) } != null) ledgerFailed = true
                            if (report.pmOk && ledgerWrite { applied.removeEngine(Engine.PM.name) } != null) ledgerFailed = true
                            // 批Z1（第五轮审查 R5-05）：pm 状态经侧表回放，三态如实——全部还原 /
                            // 部分未能还原（带计数，pm 账本保留）/ 归档不含 pm 状态记录（0.31.2 及更早的快照）
                            val base = when {
                                report.pmOk -> appCtx.getString(R.string.vm_restore_backup_ok)
                                report.pmInArchive -> qty(R.plurals.vm_restore_backup_pm_partial, report.pmFailed, report.pmFailed)
                                else -> appCtx.getString(R.string.vm_restore_backup_ifw_only)
                            }
                            if (ledgerFailed) base + ledgerFailedNote else base
                        },
                        onFailure = { appCtx.getString(R.string.vm_restore_backup_fail, failureText(it.message)) }
                    )
                }
            }
            _state.update { it.copy(applied = withContext(Dispatchers.IO) { applied.all() }, ledgerCorrupted = applied.corrupted) }
            if (ok) rescan()  // 批P2#30：恢复后现场与记录可能漂移，重扫校准
            report("restore-backup", msg)
            onDone(msg)
        }
    }

    /** 批BB RV-09：损坏账本显式重置（.corrupt 证据保留；恢复依据由用户确认丢弃） */
    fun resetLedger() {
        viewModelScope.launch {
            android.util.Log.d("SdkPruner", "resetLedger: invoked")
            withContext(Dispatchers.IO) { applied.resetCorrupted() }
            _state.update {
                val v = applied.corrupted
                android.util.Log.d("SdkPruner", "resetLedger: post-reset corrupted=$v")
                it.copy(applied = withContext(Dispatchers.IO) { applied.all() }, ledgerCorrupted = v)
            }
        }
    }

    fun clearAllIfw(onDone: (String) -> Unit) {
        viewModelScope.launch {
            var ok = false
            // 批BB RV-04：locked=false——clearIfwTransaction 内部持 OpCoordinator 共锁，
            // 成功才清 IFW 账本；失败原样保留恢复依据并如实报错
            // 批X3（M04）：应急清除=系统级写——AUDIT 只读承诺在命令边界复核（入口恒可见
            // 属批Q B03 救援例外，但例外只影响可见性，写入仍需 ROOT 模式）
            val msg = withBusy("clearifw") {
                if (!rootGate()) return@withBusy appCtx.getString(R.string.vm_need_root)
                if (ledgerCorrupted()) return@withBusy appCtx.getString(R.string.vm_ledger_corrupted)
                DisableEngine.clearIfwTransaction(appCtx).fold(
                    onSuccess = { n ->
                        ok = true
                        qty(R.plurals.vm_ifw_cleared, n, n)
                    },
                    onFailure = { appCtx.getString(R.string.vm_clear_fail, failureText(it.message)) }
                )
            }
            _state.update { it.copy(applied = withContext(Dispatchers.IO) { applied.all() }, ledgerCorrupted = applied.corrupted) }
            if (ok) {
                // 批Y3：现场重读——IFW 已清，剩余禁用=pm 状态；IFW 总数以现读为准
                refreshAfterWrite(_state.value.liveDisabled.keys.toList())
            }
            report("clear-ifw", msg)
            onDone(msg)
        }
    }

    fun visibleApps(apps: List<ScannedApp>, showSystem: Boolean): List<ScannedApp> =
        apps.filter { showSystem || !it.isSystem }

    // 用户显式勾选的选择集就是最终意志（含显式加选的 RISKY/UNKNOWN），
    // 双引擎一致处理；安全建议由默认勾选与确认句承担，不在执行层二次过滤
    private fun byTypeFor(scanned: ScannedApp, ruleIds: Set<String>): Map<String, List<String>> =
        scanned.matchedSdks
            .filter { it.ruleId in ruleIds }
            .flatMap { it.componentTypes.entries }
            .groupBy({ it.value }, { it.key })

    /** 应用用户勾选的 SDK（默认勾选 SAFE/CAUTION；用户可显式加选 RISKY/UNKNOWN） */
    fun applyRules(scanned: ScannedApp, selectedRuleIds: Set<String>, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val withBusyResult = withBusy("apply", locked = true) {
                if (!rootGate()) return@withBusy Pair(false, appCtx.getString(R.string.vm_need_root))
                if (ledgerCorrupted()) return@withBusy Pair(false, appCtx.getString(R.string.vm_ledger_corrupted))
                if (DisableEngine.isForbidden(scanned.packageName) || scanned.isSystem) return@withBusy Pair(false, appCtx.getString(R.string.vm_forbidden))
                val selected = scanned.matchedSdks.filter { it.ruleId in selectedRuleIds }
                // 批EE1（六审 B01）：共享组件去重——与 byTypeForVM 同口径
                val targets = selected.flatMap { it.matchedComponents }.distinct()
                if (targets.isEmpty()) return@withBusy Pair(false, appCtx.getString(R.string.vm_no_targets))
                val backup = snapshotIfEnabled()
                val byType = byTypeForVM(scanned, selectedRuleIds)
                // 批X2（审查 PN-03）：入口捕获引擎快照——执行/记账/结果引用同一份，消灭重读漂移
                val engineSnapshot = _state.value.engine
                // 批Y2（架构评审 C3）：IFW 只支持 activity/service/receiver——provider 在计划层剔除，
                // 执行/记账/回执同源；全 provider 选择=无支持目标，诚实失败不记账
                val effByType = if (engineSnapshot == Engine.IFW) byType.filterKeys { it != "provider" } else byType
                val effTargets = effByType.values.flatten()
                if (engineSnapshot == Engine.IFW && effByType.isEmpty()) {
                    return@withBusy Pair(false, appCtx.getString(R.string.vm_no_targets))
                }
                var preExistingTargets: List<String> = emptyList()
                // 0.33.1：写入前的归属与完整状态（null=状态读不出来，按未知记账）
                var pmOwn: RestoreAccounting.PmOwnership? = null
                var pmStatesBefore: Map<String, String>? = null
                // 0.32.1：账本写失败时撤销本次变更所需的两份"写前现场"
                val ifwBefore = if (engineSnapshot == Engine.IFW) engine.readIfwFile(scanned.packageName) else ""
                // 批FF-B1①（AA7）：PM 逐项执行的实际成功集——下游记账只记真实写入的组件
                var pmOkTargets: List<String>? = null
                // 0.35.1（PR01）：IFW 回执里“写入前已在规则文件里”的条目
                var ifwPresentBefore: List<String> = emptyList()
                val r = when (engineSnapshot) {
                    Engine.IFW -> engine.applyIfwTracked(scanned.packageName, effByType).also { rr ->
                        ifwPresentBefore = rr.getOrNull()?.presentBefore.orEmpty()
                        // 批FF-B2：IFW 为文件级原子写——结果卡以单条目记录（重试参数随行）
                        // 批HH1（S1）：失败也记 FAILED Operation——结果归属操作对失败同样成立
                        opCenter.record(
                            OperationKind.APPLY, scanned.packageName,
                            listOf(
                                if (rr.isSuccess) OperationItem("ifw-file", true, "")
                                else OperationItem("ifw-file", false, rr.exceptionOrNull()?.message?.take(120) ?: OpReason.IFW_WRITE_FAILED)
                            ),
                            appCtx.getString(
                                R.string.vm_apply_ok, "IFW", rr.fold(onSuccess = { it.requested }, onFailure = { 0 }),
                            ) + backupSuffix(backup),
                            retryRuleIds = selectedRuleIds,
                        )
                    }.map { it.requested }
                    // 批Z3（架构评审 A5）：写入前现场读——已禁用的组件记 preExisting（非本工具新增，恢复跳过）。
                    // 批BB RV-01：本 PM 桶已负责的组件排除在外——它们是本工具自己的写入，
                    // 重复 apply 不得把自有禁用污染成"外部既有状态"
                    Engine.PM -> {
                        // 0.33.1：读完整启停状态（原 readPmDisabled 只给"已禁用集"）——写入前已禁用的记
                        // preExisting；其余组件的写入前状态（默认态/显式启用）入账本，恢复时回到原状，
                        // 不再一律留一条显式"已启用"记录
                        pmStatesBefore = engine.readPmStates(scanned.packageName)
                        val owned = applied.get(scanned.packageName)?.pm?.components.orEmpty().toSet()
                        pmOwn = RestoreAccounting.pmOwnership(targets, pmStatesBefore, owned)
                        preExistingTargets = pmOwn?.preExisting.orEmpty()
                        // 批FF-B1①（AA7/方案B S1）：PM 逐项执行——只记成功集，失败项进 Operation
                        val perItem = engine.applyPmPerItem(scanned.packageName, targets)
                        val okComps = perItem.filter { it.second }.map { it.first }
                        opCenter.record(
                            OperationKind.APPLY, scanned.packageName,
                            perItem.map { (c, ok) -> OperationItem(c, ok, if (ok) "" else OpReason.PM_DISABLE_FAILED) },
                            appCtx.getString(R.string.vm_apply_ok, "PM", okComps.size) + backupSuffix(backup),
                            retryRuleIds = selectedRuleIds,
                        )
                        pmOkTargets = okComps
                        // 全失败=诚实失败（UI 保留选择重试）；部分成功=记账成功集+回执如实计数
                        if (okComps.isEmpty()) {
                            Result.failure(IllegalStateException("pm disable: all ${targets.size} components failed"))
                        } else {
                            Result.success(okComps.size)
                        }
                    }
                }
                // 批X2（审查 R04/R05）：合并记账（不覆盖同包其他 SDK）+ ruleIds 身份入账
                if (r.isFailure) return@withBusy Pair(false, appCtx.getString(R.string.vm_op_fail))
                if (engineSnapshot == Engine.IFW) {
                    // 0.35.1（PR01）：写入前已在规则文件里的条目记为“原有”（本桶早已负责的除外），恢复时不移除
                    val pre = RestoreAccounting.ifwPreExisting(
                        ifwPresentBefore, RestoreAccounting.ifwOwned(applied.get(scanned.packageName)?.ifw),
                    )
                    if (ledgerWrite {
                            applied.recordMerge(
                                scanned.packageName, engineSnapshot.name, effTargets,
                                effByType.entries.flatMap { (t, cs) -> cs.map { it to t } }.toMap(),
                                addedRuleIds = selectedRuleIds,
                                preExisting = pre,
                            )
                        } != null) {
                        // 0.32.1：撤销本次写入，不留"设备已改、账本无记录"的孤儿规则
                        refreshAfterWrite(listOf(scanned.packageName))
                        return@withBusy Pair(false, ledgerFailedAndUndone(scanned.packageName, Engine.IFW, ifwBefore, emptyList(), selectedRuleIds))
                    }
                } else {
                    // 批FF-B1①：PM 记账只记实际成功集（部分失败组件不进账本=不产生虚假管理条目）
                    if (ledgerWrite {
                            applied.recordMerge(
                                scanned.packageName, engineSnapshot.name, pmOkTargets ?: targets,
                                byType.entries.flatMap { (t, cs) -> cs.map { it to t } }.toMap(),
                                addedRuleIds = selectedRuleIds,
                                preExisting = preExistingTargets,
                                prevState = pmOwn?.prevState,
                            )
                        } != null) {
                        // 0.32.1/0.33.1：只撤销本次新造成的禁用，各组件回到写入前状态（写前已停用的外部状态不动）
                        val undo = RestoreAccounting.rollbackActions(scanned.packageName, pmOkTargets ?: targets, pmStatesBefore)
                        refreshAfterWrite(listOf(scanned.packageName))
                        return@withBusy Pair(false, ledgerFailedAndUndone(scanned.packageName, Engine.PM, "", undo, selectedRuleIds))
                    }
                }
                // 批G：写入后重读现场（展示层以现场为准）；0.35.1：统一回读（账本、现场、IFW 总数）
                refreshAfterWrite(listOf(scanned.packageName))
                buildString {
                    append(appCtx.getString(R.string.vm_apply_ok, engineSnapshot.name, r.getOrDefault(0)))
                    append(backupSuffix(backup))
                    r.exceptionOrNull()?.let { append(appCtx.getString(R.string.vm_fail_suffix, it.message ?: "")) }
                }.let { m -> Pair(r.isSuccess, m) }
            }
            // 批X2（审查 PN-06）：结构化结果——成功才由 UI 清空选择
            report("apply", "${withBusyResult.first} | ${withBusyResult.second}")
            onDone(withBusyResult.first, withBusyResult.second)
        }
    }

    fun restoreApp(scanned: ScannedApp, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = withBusy("restore", locked = true) {
                // 批X3（M04）：恢复=写操作——命令边界复核工作模式（UI 按钮已有门控，
                // 此处封堵直接调 VM 的旁路）
                if (!rootGate()) return@withBusy appCtx.getString(R.string.vm_need_root)
                if (ledgerCorrupted()) return@withBusy appCtx.getString(R.string.vm_ledger_corrupted)
                // 按 applied 记录回滚（当时真实写入集），不用当前扫描重算——
                // 否则规则更新/显式加选的组件会成为恢复盲区。
                // 批Z1/Z3（架构评审 A3/A5）：按引擎桶分别恢复；PM 跳过 preExisting
                // （写入前已禁用的组件非本工具新增，恢复保持原状并披露）。
                val entry = applied.get(scanned.packageName)
                val ifwCh = entry?.ifw
                val pmCh = entry?.pm
                // 批P0#8：保留删除——只移除本工具 applied 的 filter，外部/其他来源 IFW 规则幸存。
                // 0.35.1（PR01）：桶里记着“写入前已有”的条目（别的工具写在同名规则文件里）同样不动；
                //  旧账本没有来源信息，记录里的条目照旧移除。没有可移除的就不碰规则文件。
                val ifwTargets = RestoreAccounting.ifwRestoreTargets(ifwCh)
                val r1 = if (ifwTargets.isNotEmpty()) engine.removeIfw(scanned.packageName, ifwTargets)
                else Result.success(Unit)
                val pmTargets = pmCh?.components?.filter { it !in pmCh.preExisting.toSet() }.orEmpty()
                // 披露口径：两个桶里写入前已有的条目数（恢复保持原状）
                val skippedPre = (ifwCh?.preExisting?.size ?: 0) + (pmCh?.components?.size ?: 0) - pmTargets.size
                // 批FF-B1①：pm 逐项（失败明细进 Operation）；账本原子语义保持——
                // 任一失败=恢复失败不删账本（PN-07 保留重试依据）
                // 0.33.1：按写入前状态还原（默认态回默认态、显式启用回启用；旧账本无记录=启用）
                val perItem = engine.restorePmPerItem(
                    scanned.packageName, RestoreAccounting.restoreActions(scanned.packageName, pmCh?.prevState, pmTargets)
                )
                if (perItem.isNotEmpty()) {
                    opCenter.record(
                        OperationKind.RESTORE, scanned.packageName,
                        perItem.map { (c, ok) -> OperationItem(c, ok, if (ok) "" else OpReason.PM_RESTORE_FAILED) },
                        "",
                    )
                }
                // 批Y6（R5-17）：回执缺失按失败计——per-item 入口在校验异常时返回空表，
                // 原逻辑把"零回执"当"零失败"，会在组件仍停用时删掉账本。
                // 0.32.1（第六轮审查 R6-02）：算术在 RestoreAccounting.appRestore（纯函数，表驱动单测）
                val acct = RestoreAccounting.appRestore(
                    RestoreAccounting.AppRestoreInput(pmTargets, perItem, r1.isSuccess)
                )
                val pmFailCount = acct.pmFailCount
                val r2 = if (pmFailCount == 0) Result.success(pmTargets.size)
                else Result.failure<Int>(IllegalStateException("pm enable: $pmFailCount failed"))
                // 批X2（审查 PN-07）：失败不删恢复账本——现场仍禁用时必须保留重试依据
                val ok = acct.ok
                val ledgerFailed = ok && entry != null && ledgerWrite { applied.remove(scanned.packageName) } != null
                // 批G / 批Y6（第五轮审查 R5-12）：恢复后重读现场——失败时也回读（pm 半边可能已恢复）；
                // 0.35.1：统一回读（账本、现场、IFW 总数）
                refreshAfterWrite(listOf(scanned.packageName))
                if (ok) {
                    appCtx.getString(R.string.vm_restore_ok) +
                        (if (skippedPre > 0) qty(R.plurals.vm_restore_skip_pre, skippedPre, skippedPre) else "") +
                        (if (ledgerFailed) ledgerFailedNote else "")
                } else appCtx.getString(R.string.vm_restore_fail, failureText(r1.exceptionOrNull()?.message ?: r2.exceptionOrNull()?.message))
            }
            report("restore-app", msg)
            onDone(msg)
        }
    }
}

/** 批债33：app 勾选 → 引擎类型分组（纯函数，供 VM 与单测共用）。
 *  批EE1（六审 B01）：distinctBy 去重共享组件——两 SDK 共含同一组件时组内只保留一份，
 *  消灭确认/回执双计数与重复 filter 写入 */
fun byTypeForVM(scanned: ScannedApp, ruleIds: Set<String>): Map<String, List<String>> =
    scanned.matchedSdks
        .filter { it.ruleId in ruleIds }
        .flatMap { it.componentTypes.entries }
        .distinctBy { it.key }
        .groupBy({ it.value }, { it.key })
