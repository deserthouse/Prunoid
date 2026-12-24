package io.github.deserthouse.prunoid.core.engine

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.util.Log
import io.github.deserthouse.prunoid.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

// M3-R8：规则守护前台服务——保持进程活跃，使包安装/更新广播可投递
// （Android 15+ 对 cached 进程的 manifest receiver 强制跳过：Background execution not allowed）
// 动态注册两个 receiver：包事件（自动重应用）+ 应急清除（无 data scheme，须独立 filter）
class RuleGuardService : Service() {

    private lateinit var engine: DisableEngine
    private val packageEventGate = PackageEventGate()
    // 0.35.1（批丁 D6）：接收器后台任务的限时等待——任务在这个作用域里跑，接收器只等到点
    private val receiverTasks = ReceiverTasks(CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            // 批Z5（第五轮审查 R5-16）：同一包的包事件会在数百毫秒内重复投递（实测同一事件连到两次），
            // 重应用虽幂等，但每次都要扫描+取锁+写盘——短窗口内只处理一次
            if (!packageEventGate.admit(pkg, android.os.SystemClock.elapsedRealtime())) return
            if (AutoReapply.shouldHandle(context, pkg)) {
                Log.d("SdkPruner", "guard: package event $pkg")
                // 批X4（审查 R12）：goAsync + 后台线程——root 工作不再阻塞主线程（原 runBlocking 在主线程等待）
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        // 0.35.1（批丁 D6）：卡在取锁或 shell 上时到点收尾，不让 goAsync 的宽限超时
                        receiverTasks.run("guard: package event $pkg") { AutoReapply.process(context, pkg) }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    private val recoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!intent.getBooleanExtra(RecoveryReceiver.EXTRA_CONFIRM, false)) {
                Log.w("SdkPruner", "guard: recovery missing confirm, ignored")
                return
            }
            Log.w("SdkPruner", "guard: recovery clearing all IFW")
            // 批Y3 补 goAsync：协程生命周期不再悬在 onReceive 返回之后（前台进程侥幸可用，后台即断）
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    // 批BB RV-04：共用清 IFW 事务（共锁+成功才清账本）；失败不删恢复依据
                    // 0.35.1（批丁 D6）：限时等待，任务本身跑完为止
                    when (val r = receiverTasks.run("guard: recovery") { DisableEngine.clearIfwTransaction(applicationContext) }) {
                        null -> Log.w("SdkPruner", "guard: recovery clear not finished in time, keeps running in background")
                        else -> r.fold(
                            onSuccess = { inner ->
                                inner.fold(
                                    onSuccess = { n -> Log.w("SdkPruner", "guard: recovery cleared $n IFW files, IFW ledger entries removed") },
                                    onFailure = { e -> Log.e("SdkPruner", "guard: recovery clear failed, ledger kept", e) },
                                )
                            },
                            onFailure = { e -> Log.e("SdkPruner", "guard: recovery clear failed, ledger kept", e) },
                        )
                    }
                } finally {
                    pending.finish()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        engine = DisableEngine(this, io.github.deserthouse.prunoid.core.rules.RuleRepository(this))
        // 系统 受保护广播 → NOT_EXPORTED；应急清除需外部 adb 触发 → RECEIVER_EXPORTED
        registerReceiver(
            packageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            },
            Context.RECEIVER_NOT_EXPORTED
        )
        // 系统 受保护广播 → NOT_EXPORTED；应急清除需外部 adb 触发 → RECEIVER_EXPORTED +
        // 批X1（审查 R02）：signature 权限守卫——三方应用无法再借道清空全部 IFW
        registerReceiver(
            recoveryReceiver,
            IntentFilter(RecoveryReceiver.ACTION),
            "io.github.deserthouse.prunoid.permission.RECOVERY_BROADCAST",
            null,
            Context.RECEIVER_EXPORTED
        )
        // API 34+ 规范：显式声明与 manifest 一致的 FGS 类型
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFY_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFY_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val pi = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, io.github.deserthouse.prunoid.MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("Prunoid")
            .setContentText(getString(R.string.guard_notif_text))
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 批S1（N-1 热修）：无 root 冷启偶发 ForegroundServiceDidNotStartInTimeException——
        // 冷启窗口存在来历不明的 FGS 启动请求（早于 MainActivity.onCreate，三调用点均排除），
        // 与 ensureRuleGuard 的 stopService 竞态致服务未跑 startForeground 即被拆，AMS 仍按
        // 契约抛异常。三件套防御：
        // ① 先无条件履约 startForeground（onCreate 已调，此处兜底 restart 场景），掐死竞态窗口；
        // ② START_NOT_STICKY——sticky 重投递（intent=null）是神秘启动的头号候选，掐断源头；
        // ③ 配置自检——即使被误启动（realtime 档未开）也立刻自停，不留常驻通知。
        // 探针留档：下次再现时 intent 是否为 null 可直接定案归因（null=系统重投递）。
        Log.d("SdkPruner", "guard: onStartCommand intentNonNull=${intent != null} flags=$flags startId=$startId")
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFY_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFY_ID, buildNotification())
        }
        // 批X4（M08）：配置自检移入后台协程（原 runBlocking 阻塞主线程读 DataStore）；
        // startForeground 已同步履约，异步自停不违反 FGS 契约
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                val on = io.github.deserthouse.prunoid.core.rules.SettingsRepository(this@RuleGuardService)
                    .settings.first()
                    // 批己 J1（外部审查 PR06）：判据与 Activity 启动、ViewModel 的设置订阅共用 GuardPolicy
                    .let { GuardPolicy.shouldRun(it) }
                if (!on) {
                    Log.d("SdkPruner", "guard: config off, self-stopping")
                    stopSelf()
                }
            } catch (e: Exception) {
                Log.e("SdkPruner", "guard: config check failed", e)
            }
        }
        // START_STICKY→NOT_STICKY：前台服务对 LMK 几乎免疫，重启覆盖面交给 BootReceiver/主界面兜底；
        // 而 sticky 重投递正是 N-1 神秘启动的头号嫌疑（重投递还附带 startForeground 义务，风险不对称）
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        unregisterReceiver(recoveryReceiver)
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "rule_guard"
        const val NOTIFY_ID = 1
    }
}
