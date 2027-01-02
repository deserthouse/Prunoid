# Prunoid 路线图与开发计划

> Prunoid development roadmap. Milestones land when their acceptance criteria pass on emulator (rooted) before anything else.

## 总路线：三里程碑 + 一个持续动作

```
M1 最小可用 ──→ M2 规则生态 ──→ M3 自动化与共建
（扫描+禁用+内置规则）  （订阅+双引擎）  （自动重应用+Magisk+社区）
        └──── 持续动作：规则库运营（冷启动 → 社区 PR → CI 校验）
```

## M1：最小可用（目标：实机上能安全地完成一次"扫描→识别→禁用→恢复"）

**R1 项目脚手架**（半天级）
- 对齐 OptIcon 工具链：Gradle 9.5.1 / AGP 9.2.1 / Kotlin 2.2.10 / Java 21 / compileSdk=targetSdk=37 / minSdk 31
- 单 `:app` 模块、无 DI、命名空间 `io.github.deserthouse.sdkpruner`
- 依赖：libsu / kotlinx-serialization-json / DataStore / Coil / OkHttp / Compose BOM + material3 1.5.x（M3E）
- 验收：空壳 app 在模拟器构建安装运行

**R2 规则 schema + 冷启动快照**（1~2 天级）
- schema：Thanox/Blocker 共用范本扩展 `name/company/category/detect/components/safeToBlock/sideEffect/whitelist/source[]/confidence/contributors`（source/confidence 为我们独有，逐条可溯源）
- 冷启动合并脚本（Python，本地留档）：正源 blocker-general-rules(468) + LCR v44 骨架（识别锚点）+ Fuck.AD 类名(16 家) + oF2pks 事实参考；产出内置快照 JSON 打进 assets
- 验收：快照条数 ≥400，逐条带 source 字段，schema 校验通过
- 红线执行：Exodus ODbL 数据不进快照；GPL/AGPL/无协议源零拷贝

**R3 扫描器**（1 天级）
- PackageManager 枚举第三方 app + 四类组件；按规则 detect 匹配 → SDK 识别报告（命中规则、组件清单、safeToBlock 分级）
- 系统 app 直接排除（M1 不碰）
- 验收：模拟器上对装有多家 SDK 的样本 app 出正确识别报告

**R4 禁用引擎 + 安全层**（2 天级，本项目的心脏，宁可慢）
- IFW 主引擎：libsu root shell 写 `/data/system/ifw/<pkg>.xml`（参考 blocker core/ifw-api 的 CRUD 语义：空规则删文件、按包分文件）
- pm disable 辅引擎：按组件粒度 + 状态回读
- 安全层（M1 门槛，不可裁剪）：一键恢复/一键清除全部 IFW 规则；系统/框架组件白名单硬拦截（数据底座 = blocker-general-rules 的 875 条框架组件知识）。~~操作前自动全量备份~~ → 2026-09-19 演进：备份转为可选机制（默认关闭、份数自由、apply 前时点快照），安全底线由写前校验+原子写入+现场正向推导恢复承担
- 验收：模拟器验证 UI 与状态机；root 写入逻辑在脚本级单测；实机验收由用户执行

**R5 M3E UI**（1~2 天级）
- 三屏：app 列表（图标+已识别 SDK 徽标）→ app 详情（SDK 分组、组件清单、安全等级着色）→ 操作（选规则应用/恢复，含确认与备份提示）
- 验收：扫描 100+ app 不卡顿，中性审计口径文案（不营销化、不预装自动禁用）

**M1 完工标准**：模拟器全流程通过 + 实机（用户 root 设备）完成一次真实禁用与恢复，全程有备份可回滚。

## M2：规则生态（依赖 M1）

- 规则订阅：OkHttp 拉取版本化规则源（官方源 = 我们的双仓之二），本地缓存与增量更新，支持自定义源 URL
- 双引擎切换：IFW / pm disable 用户可选，UI 呈现两引擎差异说明（app 可自恢复 vs 无感知）
- 安全等级细化：safeToBlock 三级展示、sideEffect 文案完善（数据来自冷启动快照的 source/confidence）
- ~~可选：Exodus ODbL 通道~~ → 2026-10-24 裁决不做：blocker 正源已同步 Exodus 名录（Apache-2.0 传导，v14 实证 ACRA/Sentry 等入库），独立通道增益趋零
- 完工标准：换机/重装后仅凭订阅 URL 恢复全部规则

## M3：自动化与共建（依赖 M2）

- PACKAGE_ADDED/REPLACED 监听 → 后台重扫描 → 增量重应用（AdHammer 已实证可行；更新引入新组件的场景正好是价值点）
- 轻量恢复入口：adb 广播触发"清除全部 IFW 规则"（am broadcast 即可救砖）+ README 恢复教程
- ~~安全模式（N 次启动失败自动清规则）~~ → **2026-09-17 降级**：本项目只改第三方 app 不碰系统，bootloop 为 bug 类风险而非设计类风险，由写前 XML 校验 + 原子写入 + 强制备份覆盖（见 M1-R4），不再做启动计数机制
- ~~Magisk 模块模式~~ → **条件触发项**：仅当实机验收发现 OEM ROM 限制 app 直写 /data/system/ifw 时再做（AOSP 系模拟器直写+热加载已实证 OK）
- 规则库社区共建上线：双仓 Apache-2.0，PR 模板 + CI schema 校验 + 冲突检测（效仿 LCR/ETIP 流程）
- 完工标准：第三方 PR 能走完 CI 合入并被 app 订阅生效

## 分发与口径（贯穿）

- 双仓：app 仓 + 规则仓，均 Apache-2.0 + NOTICE（LCR/blocker-general-rules 继承署名）
- 渠道：仅 GitHub Releases。~~IzzyOnDroid → F-Droid 渐进 + Codeberg/GitLab 镜像~~ → 2026-10-24 用户裁决：不上 GitHub 以外的其他渠道，无渠道扩展承诺
- 对外口径：中性"SDK 组件审计/管理工具"；命名与素材无"Ad"字样（版权炮规避）

## 风险对照（详见调研报告 §5）

| 风险 | 缓解 | 落点 |
|---|---|---|
| 误禁系统组件 bootloop | 系统包白名单硬拦截（设计上只碰第三方 app，够不到开机链路）；写前 XML 校验 + 原子写入防坏文件；强制备份 + 一键恢复 + adb 广播清除 | R4（已实现）→ M3 补广播入口 |
| IFW 不拦隐式广播 | intent-filter 规则补 + pm 兜底 | R4 起步，M2 细化 |
| 版权炮 | 中性命名/口径/分发 | 贯穿 |
| 协议传染 | ODbL 隔离、GPL 零接触、source 溯源 | R2 起每阶段 |

## Status

- ✅ M1/M2/M3 complete and verified (rooted emulator, Android 16 baseline)
- ✅ v0.10–v0.15: LSPosed declarative groundwork (experimental, off by default); walk-assert verification pipeline; M3E alignment passes
- ✅ v0.16–v0.21: operation-result protocol (four states, per-item outcomes), SDK archive rework, RuleGuard realtime reapply hardening, batch remediation from four external audits
- ✅ v0.22–v0.24: cross-app management destination, plan-sourced bulk actions (RuleActionPlanner), row live-state model, browsing-context preservation, settings five-task-group layout
- ✅ v0.25–v0.26: stable line (pre-release flag dropped); detail work-zone rework closes the 360dp first-screen finding; rule repo v13/v14 with byte-level reproducible rebuilds (rebuild-check CI gate)
- ✅ v0.26.2–v0.28.0 (2026-10-28 review consumed): contract fixes (frozen bulk plan incl. scope/engine pass-through, all-fail terminal result, recovery card always visible) followed by UI task-structure rework (detail workspace, manage plan card, settings grouping, archive/stats/backup presentation)
- ✅ v0.28.1–v0.29.0 (2026-10-29 source review consumed): bulk PM ownership/preExisting, per-item receipts, result identity & full-detail sheet, bottom-bar height budget, backup sheet states, shared text tracks
- ✅ v0.30.0 (2026-10-30 M3E reviews consumed): consistency batch — risk-dot light/dark parity, stats top bar & empty state, list scroll preservation, unified failure indicators, settings secondary page
- ✅ v0.30.1–v0.32.0 (2026-11-05..24, four review rounds consumed): ledger atomic replace and failure handling, restore transaction lock, per-item auto-reapply accounting, shell boundaries, sort/filter propagation, backup three-state flow, archive/library consistency; backup restore now replays pm component states through the system API (first time it actually works)
- ✅ v0.32.1 (2026-11-25): pm replay treats "state unreadable" as a failure instead of "app uninstalled"; applying rules auto-rolls-back when the ledger cannot be written; pm commands quote component names containing `$` (inner classes / activity-aliases); bundled rules v15; one-command device smoke gate (15 write-path flows) added to the release gate
- ✅ v0.33.0 (2026-11-25): the experimental "global SDK declaration" toggle and the bundled Xposed module entry are removed from stable builds (unverified since introduction; would return as a separate product)
- ✅ v0.33.1 (2026-11-28): bulk disable rolls back every app whose ledger write failed (device and ledger stay consistent, so a retry no longer misclassifies those disables as pre-existing); pm restore returns components to their pre-apply state; bulk partial failures list the failed components; "Clear all IFW" is greyed out without root; release smoke gate extended to 20 write-path flows
- ✅ v0.33.2 (2026-11-28): bundled rules v16 — upstream sync (+42 SDKs; 12 existing rules gain package prefixes) with two prefix rulings so the same components are not counted under two SDKs (Pangolin ↔ Douyin Live Lite, DataFinder ↔ Volcengine OneKit); README screenshots refreshed
- ✅ v0.33.3 (2026-12-12): patch from the same-device visual comparison (2026-11-30) and the 2026-12-11 polish review — the three root pages no longer reserve the status bar twice; root tabs switch instantly and destination crossfades are 150 ms; 19 mislabelled SDK brand icons corrected (plus Sentry; 7 generic-name entries unmapped); monochrome brand icons get a fixed foreground; stats bar tracks are visible in light themes; a bulk operation that writes some components is "partly completed" with component counts, and per-app reasons are localised; stats/library numbers de-duplicated; archive card re-ordered; lists update instantly while typing; the manage page keeps the chosen bulk scope across configuration changes; guard tests added (18 in total); release smoke gate flows 18/19/22 assert the rendered result card and sheet; README screenshots refreshed
- ✅ v0.34.0 (2026-12-13): settings home is a directory (preferences, management, a one-line About) with forms, the emergency command text and the credits on sub-pages; app language and work mode are one-line rows that open single-choice sheets; home app icons share one placeholder (full-bleed icons inset, brand silhouette kept) and the subscription dot moves to the rule-sources row; the archive sheet keeps its fold row and actions pinned while the component list expands; clearing the app-list query returns to the top; the SDK library no longer flashes a misplaced window when sort, scope, filter or query changes; about-card feedback shows on the About page; "View all" follows the item count in English; guard and logic tests added (32 in total); release smoke gate flows 6/8/9/10/17 follow the sub-pages and flows 18/19 capture English, dark and 360dp evidence; README screenshots refreshed
- ✅ v0.35.0 (2026-12-14): detail page tightened — one-row header with the two facts merged, the count line merged with the zero-preselection note, SDK rows as one continuous list; the apply area (count, engine, apply button) appears with the selection while “Restore” stays while this tool has a record and the bar collapses when nothing is shown; the list keeps a just-selected row above the growing bar; query, filter, tab and tools state survive configuration changes, and the landscape first screen now shows an SDK row; guard tests added (seven, including a brace-level check; 219 JVM tests in total); release smoke gate flows 10/17 follow the on-demand apply area, flow 2 captures the apply/restore side-by-side matrix and flow 4 the in-progress restore; the walk detail steps are rewritten; README screenshots refreshed
- ✅ v0.35.1 (2026-12-22): **receiver rules become effective** — they were written under a `<receiver>` block that the Intent Firewall skips (only activity / service / broadcast are read), so IFW-disabled receivers had never been blocked; they are now written under `<broadcast>`, and the blocks written by 0.35.0 and earlier are renamed in place at the first root-mode start and on every rewrite (audit mode leaves them as they are); editing a same-named rule file now touches only this tool's own entries and keeps foreign bytes intact, and disable/restore skip entries that were already in the file before the write; the manage-page switch and the “unrecognised components” disable roll back when the ledger write fails; every write path re-reads the live state afterwards; a just-selected row is kept above the growing bar even under heavy jank; state messages show once; package-event receiver tasks have an 8-second release; the emergency command is corrected to `adb shell "su -c 'am broadcast …'"` (the `su 0 am broadcast …` form printed in 0.35.0 is not sent on Magisk); 33 tests added (252 JVM tests); smoke gate flows 23–27 added (foreign entries, switch × ledger failure, unrecognised × ledger failure, emergency command, receiver rules) and evidence frames are named by flow and step; the release ran the change-related gate subset only (flows 7, 9, 13 and 17 wait for the next full test round)
- ✅ v0.35.2 (2026-12-24): settings and copy — the auto-reapply description follows the switch (off / reconcile on open / realtime re-apply), the guard service's start/stop is decided in one place, and the on-open reconcile runs once after settings and UI state are ready instead of after every settings change; the add-source dialog is a fresh form each time (stale errors and late results no longer leak into it), submitting the same URL refreshes the existing source instead of adding a second one, and plain-http addresses get a warning under the field; the backup page shows “saved” only after the keep count is written and read back, and the empty state follows the switch; “select none” becomes “deselect filtered” with a separate “clear all”, and selections outside the filter are named in the toolbar and the bar; empty states on the home page, the detail page and the SDK library are split per cause with a way out; English count strings use plurals and keep the spaces before appended fragments (“categories (19 hits)”); at 360dp·1.3× the apply/restore buttons stack instead of clipping; 17 tests added (269 JVM tests); the smoke gate gains a change-based flow selector (`--select-since`) and this release ran all 27 flows on the pre-commit build (494 checks; flows 10 and 22 needed a rerun — both harness-side)
- ✅ v0.36.0 (2027-01-01): **SDK management page rearranged** (external review PR04 / PR05; mockups approved by the user) — one scrollable column in the order search → scope → plan card → receipt → app list, so short screens and landscape no longer squeeze fixed areas; the query and the scope are saved as a pair (a new query defaults to “filtered hits”, the two scopes are an exclusive single choice, “all hits” states how many apps are not shown and how many are in the plan outside the list, and the confirm dialog states how many apps will be disabled) and are cleared on leaving while surviving configuration changes; the plan card is one card whose button takes its own row at every width and explains in place when it is disabled; bulk results are one expandable receipt (summary generated in the current language, per-app groups, every failure reachable, full class names copyable, the detail sheet lists every row, up to 200 failed components kept per app); app rows are explicit actions (“Restore N items” / “Apply …”) with ownership counts instead of switches, and the restorable count and the restore path come from the same function; a resource-format guard test catches plural positional arguments written as %2$ / %3$ (the candidate build crashed on opening the confirm dialog while the compiler and lint stayed silent); 24 tests added (293 JVM tests); this release ran all 27 gate flows on the pre-commit build (521 checks; flows 22, 24 and 25 needed a rerun — all harness-side)
- ✅ v0.37.0 (2027-01-02): **visual polish** (external review PR10–PR12; the narrow-screen change and the landscape detail change were shown as mockups and approved by the user) — the home list marks the worst disable risk of each app with a symbol plus its label (circle-exclamation for risky / unknown impact, triangle-exclamation for “use caution”, nothing for apps whose hits are all safe to disable) instead of a bare colour dot that read like a malware rating; at widths below 380dp the ad / push composition moves under the package name so the counts stay on the list while the package name keeps its full row; in landscape the home header puts search, filter and sort on one row (two complete rows on the first screen) and the detail page collapses to a one-line header with the tabs beside the toolbar and a slimmer bottom bar (two complete SDK rows); the SDK archive sheet shows the purpose once (full description on demand), splits “side effects” from “disable risk per rule”, lists component groups first with copyable class names and a copyable link, labels Chinese rule text as the original in non-Chinese UIs, and in the library context states apps · matched components · rule anchors (or “not found on this device · N rule anchors”); the library page uses a funnel for filter and up/down arrows for sort and shows the current order in the subtitle; the stats page draws a 3dp track under an 8dp data bar, shows “<1%” for non-zero categories rounded to zero, lets the remaining categories collapse again, gives ranking rows a 48dp minimum height with a trailing chevron and merges each prefix with its count for screen readers; 8 tests added (301 JVM tests); this release ran all 27 gate flows on the pre-commit build in one pass (520 checks, no reruns)
- ✅ v0.37.1 (2027-01-02): **dialog windows** — the confirm dialog's window is now a full-screen window that draws its own scrim (the way the bottom sheets already do) instead of a platform-dimmed floating window: the system forces light status-bar icons on dimmed windows, so closing a dialog on a light theme flashed the status bar white for a few frames; the icon appearance now matches the main window for the whole open/close cycle (tap-outside, back, the buttons and the 320dp width are unchanged, the keyboard now lifts the panel instead of panning the whole window, and the scrim is 32% like the sheets); the backup sheet skips its half-height state, so after editing the copies-to-keep field one back hides the keyboard and the next closes the sheet (the rule-source dialog already closed in two presses — the earlier note that it needed three was wrong); 4 tests added (305 JVM tests); gate: all 27 flows ran on the pre-commit build (the dialog host is not in the selector's registry, which picked only 9) — 20/27 on the first pass while the emulator was slowing down after four hours of testing, the remaining 7 passed when rerun after a cold boot (521 checks merged, baseline restored and checked after each segment); the release package was install-checked against the gate build; cold-boot re-check belongs to the next full test round.
- Rules repo: v17 = 2,148 entities (LibChecker-Rules ed463cc + blocker-general-rules 1b05eb7; validator warnings 707 → 716); v16 = 2,121 entities (LibChecker-Rules 7815d0c + blocker-general-rules 312d42b; 24 explicit categories, 40 authored descriptions, 2 prefix rulings, 1 alias; the build script now sorts glob results by separator-normalised paths, so the Windows local build is byte-identical to the Linux CI artifact); v15 = 2,079 entities (category-regex fixes, 450 authored descriptions); subscription endpoints main/vN both live
- Pending user scope: TalkBack / large-font accessibility matrix. Distribution: GitHub Releases only (user decision 2026-10-24, no other channels)

> 本地维护文档，进度事实源另见 project_status.md 与持久记忆（本文件由仓库同步，Status 段对外可读）。