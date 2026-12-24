package io.github.deserthouse.prunoid.core.engine

import io.github.deserthouse.prunoid.core.rules.SettingsRepository

/** 守护前台服务（RuleGuardService）该不该在跑。
 *
 *  只由三项设置决定：自动重应用总开关、Root 工作模式、档位 = 实时。此前这个判断在三处各写一遍
 *  （Activity 启动、ViewModel 的设置订阅、服务的配置自检），总开关的 setter 里还有第四处——不看档位
 *  直接起服务，“打开时”档下拨一下总开关就会闪一条常驻通知，再被服务的自检停掉（外部审查 PR06）。
 *  四处收到这里，改条件只改一处。 */
object GuardPolicy {
    fun shouldRun(autoReapply: Boolean, workMode: String, reapplyMode: String): Boolean =
        autoReapply && workMode == "root" && reapplyMode == "realtime"

    fun shouldRun(s: SettingsRepository.Settings): Boolean =
        shouldRun(s.autoReapply, s.workMode, s.reapplyMode)
}
