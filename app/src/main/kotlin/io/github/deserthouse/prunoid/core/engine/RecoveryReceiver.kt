package io.github.deserthouse.prunoid.core.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import io.github.deserthouse.prunoid.core.rules.RuleRepository

// 轻量恢复入口（路线图 M3）：UI 无法启动时的救砖通道
// 用法：adb shell "su -c 'am broadcast -a io.github.deserthouse.prunoid.action.CLEAR_IFW --ez confirm true'"
// 广播受 signature 级权限保护，须以 root 身份发送（shell uid 过不了权限检查）。不要写成
// `su 0 am broadcast -a …`：Magisk 的 su 会把命令名后面的选项当成自己的选项（0.35.1 更正）。
// --ez confirm true 为强制确认位，防止第三方应用随手广播清除用户规则
class RecoveryReceiver : BroadcastReceiver() {

    // 0.35.1（批丁 D6）：接收器后台任务的限时等待（到点 finish 接收器，任务跑完为止）
    private val receiverTasks = ReceiverTasks(CoroutineScope(SupervisorJob() + Dispatchers.IO))

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        if (!intent.getBooleanExtra(EXTRA_CONFIRM, false)) {
            Log.w("SdkPruner", "recovery: missing confirm extra, ignored")
            return
        }
        Log.w("SdkPruner", "recovery: clearing all IFW rules (adb)")
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                receiverTasks.run("recovery") {
                    // 批BB RV-04：走共用事务（共锁+成功才清账本）；失败不再删恢复依据
                    val r = DisableEngine.clearIfwTransaction(context)
                    Log.w("SdkPruner", "recovery: clear transaction " + (r.getOrNull()?.let { "ok: $it IFW files, IFW ledger entries removed" } ?: ("failed: " + r.exceptionOrNull()?.message)))
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "io.github.deserthouse.prunoid.action.CLEAR_IFW"
        const val EXTRA_CONFIRM = "confirm"
    }
}
