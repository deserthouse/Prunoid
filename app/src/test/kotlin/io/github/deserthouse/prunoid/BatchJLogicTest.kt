package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.core.rules.SourceUrl
import io.github.deserthouse.prunoid.ui.backupTimeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批己 J2/J3 的纯逻辑：规则源地址规范化（PR07）与恢复点时间标签（PR08）。 */
class BatchJLogicTest {

    @Test
    fun `同一个地址的不同写法规范化后相同`() {
        val base = "https://Raw.githubusercontent.com/deserthouse/Prunoid-Rules/main/rules/snapshot.json"
        val norm = SourceUrl.normalize(base)
        for (variant in listOf(
            base,
            "  $base  ",
            "https://raw.githubusercontent.com/deserthouse/Prunoid-Rules/main/rules/snapshot.json#v17",
            "HTTPS://raw.githubusercontent.com:443/deserthouse/Prunoid-Rules/main/rules/snapshot.json",
        )) {
            assertEquals(variant, norm, SourceUrl.normalize(variant))
        }
        // id 由规范化后的地址生成——同一个地址换写法不会再变成两条
        assertEquals(SourceUrl.idFor(base), SourceUrl.idFor(" $base "))
        assertEquals("src_", SourceUrl.idFor(base).take(4))
    }

    @Test
    fun `规范化只动不该区分的部分`() {
        // 路径大小写、查询参数、非默认端口保留
        assertEquals(
            "https://example.com/Rules/Snapshot.json?v=2",
            SourceUrl.normalize("https://Example.com:443/Rules/Snapshot.json?v=2"),
        )
        assertEquals("http://example.com:443/a", SourceUrl.normalize("http://example.com:443/a"))
        assertEquals("http://example.com/a", SourceUrl.normalize("http://example.com:80/a"))
        assertEquals("http://example.com:8080/a", SourceUrl.normalize("http://example.com:8080/a/"))
        // 末尾斜杠不算差别；根路径的斜杠一并去掉
        assertEquals("https://example.com", SourceUrl.normalize("https://example.com/"))
        assertEquals("https://example.com/a", SourceUrl.normalize("https://example.com/a/"))
        // userinfo 不参与比较；IPv6 字面量带方括号
        assertEquals("https://example.com/a", SourceUrl.normalize("https://user:pw@example.com/a"))
        assertEquals("https://[::1]:8443/a", SourceUrl.normalize("https://[::1]:8443/a"))
        assertEquals("https://[::1]/a", SourceUrl.normalize("https://[::1]/a"))
        // 路径里的字母不改变大小写
        assertNotEquals(SourceUrl.normalize("https://example.com/A"), SourceUrl.normalize("https://example.com/a"))
    }

    @Test
    fun `不是 http 或 https 地址、或没有主机名就不能当规则源`() {
        assertNull(SourceUrl.normalize(""))
        assertNull(SourceUrl.normalize("   "))
        assertNull(SourceUrl.normalize("ftp://example.com/a"))
        assertNull(SourceUrl.normalize("example.com/a"))
        assertNull(SourceUrl.normalize("https:///a"))
        assertNull(SourceUrl.normalize("https://"))
        assertNull(SourceUrl.normalize("http://"))
        assertNull(SourceUrl.normalize("file:///sdcard/a.json"))
        assertTrue(SourceUrl.normalize("http://127.0.0.1:8765/snapshot.json") != null)
        assertTrue(SourceUrl.normalize("https://my_host/example.json") != null)
    }

    @Test
    fun `明文提示只看 scheme`() {
        assertTrue(SourceUrl.isPlainHttp(" http://example.com/a"))
        assertTrue(SourceUrl.isPlainHttp("HTTP://example.com"))
        assertFalse(SourceUrl.isPlainHttp("https://example.com"))
        assertFalse(SourceUrl.isPlainHttp("example.com"))
    }

    @Test
    fun `恢复点文件名转成人可读时间`() {
        assertEquals("2026-12-22 03:12:04", backupTimeLabel("/data/data/io.github.deserthouse.prunoid/files/backups/backup_20261222-031204.tar.gz"))
        assertEquals("2026-12-22 03:12:04", backupTimeLabel("backup_20261222-031204.tar.gz"))
        // 不合这个格式的名字原样返回
        assertEquals("manual-copy.tar.gz", backupTimeLabel("/x/manual-copy.tar.gz"))
        assertEquals("odd_name", backupTimeLabel("odd_name"))
    }
}
