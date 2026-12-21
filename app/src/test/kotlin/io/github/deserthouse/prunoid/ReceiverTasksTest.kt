package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.core.engine.ReceiverTasks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35.1（批丁 D6）：接收器后台任务的限时等待——慢任务到点收尾、不留挂起的等待；任务本身不取消。 */
class ReceiverTasksTest {

    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test
    fun `slow task releases the receiver at the deadline and logs why`() = runBlocking {
        val logs = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var finished = false
        val scope = scope()
        try {
            val tasks = ReceiverTasks(scope, timeoutMs = 100, log = { logs += it })
            val t0 = System.nanoTime()
            val r = tasks.run("guard: package event demo.app") { gate.await(); finished = true }
            val ms = (System.nanoTime() - t0) / 1_000_000
            assertNull(r)
            assertTrue("waited ${ms} ms", ms < 2_000)
            assertEquals(1, logs.size)
            assertTrue(logs[0], logs[0].contains("demo.app") && logs[0].contains("100 ms"))
            // 任务没有被取消：放行后照常跑完
            delay(50)
            assertTrue(!finished)
            gate.complete(Unit)
            delay(200)
            assertTrue(finished)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `fast task returns its result and logs nothing`() = runBlocking {
        val logs = mutableListOf<String>()
        val scope = scope()
        try {
            val r = ReceiverTasks(scope, timeoutMs = 5_000, log = { logs += it }).run("x") { 42 }
            assertEquals(42, r?.getOrNull())
            assertTrue(logs.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a failing task is delivered as a failed result`() = runBlocking {
        val scope = scope()
        try {
            val r = ReceiverTasks(scope, timeoutMs = 5_000, log = {}).run("x") { error("boom") }
            assertNotNull(r)
            assertEquals("boom", r!!.exceptionOrNull()?.message)
        } finally {
            scope.cancel()
        }
    }
}
