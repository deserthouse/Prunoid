package io.github.deserthouse.prunoid.core.rules

/** 批甲 A7：档案卡"用途与影响"的阅读顺序——用途一句话 → 禁用影响 → 完整说明。
 *  只用规则现有字段：[descriptionLead] 取描述的首句（到第一个句末标点或换行为止，不超过 [LEAD_MAX] 字）
 *  作"用途一句话"；界面在它不等于整段描述时，把整段描述原样放在"完整说明"里，不丢信息。
 *  首句超过 [LEAD_MAX] 字或没有句末标点时，在 [LEAD_MAX] 字内的最后一个停顿处截断并加省略号。
 *  上限取 48：内置快照里约八成规则的首句不超过这个长度，常规屏与 360dp 下都是两行以内。 */
const val LEAD_MAX = 48

private val SENTENCE_END = Regex("[。！？!?]|\\r?\\n")
private val CLAUSE_END = Regex("[，,、；;：:]")

fun descriptionLead(raw: String): String {
    val text = raw.trim()
    if (text.isEmpty()) return ""
    val sentence = SENTENCE_END.find(text)
    if (sentence != null && sentence.range.first + 1 <= LEAD_MAX) return text.substring(0, sentence.range.first + 1).trim()
    if (text.length <= LEAD_MAX) return text
    val window = text.substring(0, LEAD_MAX)
    val lastPause = CLAUSE_END.findAll(window).lastOrNull()?.range?.first
    val cut = if (lastPause != null && lastPause >= 8) lastPause else LEAD_MAX
    return window.substring(0, cut).trim() + "…"
}

/** 批庚 G2（外部审查 PR11）：规则描述里有没有汉字——非中文界面上，中文描述要标成“规则原文”。
 *  只认汉字（统一脚本 HAN）；标点（含中文标点，Unicode 归 Common）、数字、拉丁字母、日文假名与韩文
 *  都不算，规则描述里混排的英文产品名也不会误触发。 */
fun hasHan(text: String): Boolean = text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
