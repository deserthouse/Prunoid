package io.github.deserthouse.prunoid.core.engine

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 0.35.1（批丁 D6）：广播接收器 goAsync() 后台任务的限时等待。
 *
 *  系统给 goAsync() 的宽限有限（前台广播约 10 秒，超出按 ANR 处理）。自动重应用要扫描、取全局写锁、
 *  跑 root shell——卡在取锁或 shell 上时，接收器不能无限等下去。
 *
 *  做法：任务在自己的作用域里跑，接收器只等到 [timeoutMs]；到点记下原因并收尾（finish 接收器）。
 *  任务本身不取消——写操作半途被取消会留下“设备已改、账本没记”的孤儿规则，让它跑完更安全。
 *  等待与计时用协程原语，JVM 可测（日志经 [log] 注入）。 */
internal class ReceiverTasks(
    private val scope: CoroutineScope,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val log: (String) -> Unit = { Log.w("SdkPruner", it) },
) {
    /** 返回 null = 到点没跑完（任务继续在后台）；否则为任务结果（抛出的异常包在失败的 Result 里） */
    suspend fun <T> run(tag: String, block: suspend () -> T): Result<T>? {
        val done = CompletableDeferred<Result<T>>()
        scope.launch { done.complete(runCatching { block() }) }
        val r = withTimeoutOrNull(timeoutMs) { done.await() }
        if (r == null) log("$tag: not finished within $timeoutMs ms — receiver released, task keeps running in background")
        return r
    }

    companion object {
        /** 比 goAsync 的 10 秒宽限留出余量（finish 本身也要时间） */
        const val DEFAULT_TIMEOUT_MS = 8_000L
    }
}
