package io.github.deserthouse.prunoid

import java.io.File

/** 源码/资产守卫测试共用的根目录定位：单测在模块目录下运行，取 src/main。
 *  环境变量 PRUNOID_GUARD_ROOT 可把它指到别处的 src/main——用来验证守卫自身的灵敏度
 *  （指向改版前的源码与资产时，新守卫必须失败）。 */
internal object GuardRoot {
    fun get(): File =
        System.getenv("PRUNOID_GUARD_ROOT")?.takeIf { it.isNotBlank() }?.let { File(it) }
            ?: listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
}
