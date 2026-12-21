package io.github.deserthouse.prunoid.core.engine

/** 0.35.1（批丁 D1 / 外部审查 PR01）：IFW 规则文件的无损编辑。
 *
 *  旧做法是“解析出组件名 → 整个文件按本工具的格式重建”：同名规则文件里其他工具写的条目会被一并规范化
 *  （`block="false"` 变成 `true`，作用条件丢失）。这里把文件切成带原文位置的规则块，增删只动本工具自己的
 *  条目，其余内容一字不改。文件结构认不出来（根不是 `<rules>`、标签不配对）返回 null，调用方不得改写。
 *  纯函数，JVM 可测。 */
internal object IfwRuleFile {

    /** 写前读取的三态：不存在 / 存在但读不出 / 读到内容 */
    sealed class Read {
        object Absent : Read()
        data class Unreadable(val why: String) : Read()
        data class Content(val text: String) : Read()
    }

    // 与 IfwXmlBuilder.buildByTag 的头尾同一形态——规则块原文由它生成后去头尾得到（IfwRuleFileTest 锁定）
    private const val HEADER = "<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>\n<rules>\n"
    private const val FOOTER = "\n</rules>\n"

    internal class Node(
        val name: String,
        val start: Int,
        val openEnd: Int,
        var end: Int,
        val attrs: String,
        val selfClosing: Boolean,
    ) {
        val children = ArrayList<Node>()
    }

    /** 解析后的规则文件（object 内部使用；对外只经 [parse]、[Doc.add]、[Doc.remove]） */
    internal class Doc(private val text: String, private val rules: Node) {

        private val parentOf = HashMap<Node, Node>()

        init {
            index(rules, null)
        }

        private fun index(n: Node, p: Node?) {
            if (p != null) parentOf[n] = p
            n.children.forEach { index(it, n) }
        }

        private fun filters(): List<Node> {
            val out = ArrayList<Node>()
            fun walk(n: Node) {
                n.children.forEach { c -> if (c.name == "component-filter") out += c; walk(c) }
            }
            walk(rules)
            return out
        }

        private fun blockNames(n: Node): List<String> =
            n.children.filter { it.name == "component-filter" }.mapNotNull { attrValue(it.attrs, "name") }

        private fun clsOf(n: Node): String? = attrValue(n.attrs, "name")?.substringAfter('/')

        /** 文件里现有的全部 component-filter 名（“包名/类名”，原样） */
        fun filterNames(): Set<String> = filters().mapNotNull { attrValue(it.attrs, "name") }.toSet()

        /** [pkg] 名下的组件类名（去掉 “pkg/” 前缀；其他包、或别的写法的条目不算） */
        fun componentsOf(pkg: String): Set<String> {
            val prefix = "$pkg/"
            return filters().mapNotNull { attrValue(it.attrs, "name") }
                .filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
        }

        private fun prevSibling(n: Node): Node? {
            val sibs = parentOf[n]?.children ?: rules.children
            val i = sibs.indexOf(n)
            return if (i > 0) sibs[i - 1] else null
        }

        data class Added(val text: String, val names: List<String>)

        /** 本工具自己写的 [tag] 类型规则块：原文与为同样内容生成的格式逐字节相同。0.35.0 及以前把
         *  接收器写在 <receiver> 下（系统不认）——这种块也算本工具的，并入时改名为 <broadcast> */
        private fun isOwnBlock(n: Node, tag: String): Boolean {
            val own = if (n.name == "receiver") {
                text.substring(n.start, n.end).replace("<receiver", "<broadcast").replace("</receiver>", "</broadcast>")
            } else text.substring(n.start, n.end)
            return (n.name == tag || n.name == "receiver") && own == blockText(tag, blockNames(n).sorted())
        }

        /** 增写 [byType]（组件类型 → 类名）里文件中还没有的条目。能并入的块只有一种：本工具自己写的
         *  同类型规则块（[isOwnBlock]）——并入后仍按名字排序；否则在最后一个规则块之后追加新块。
         *  既有内容一字不改。[names] 是新增条目的全名（“包名/类名”），为空时原文原样返回。 */
        fun add(pkg: String, byType: Map<String, List<String>>): Added {
            val existing = filterNames().toMutableSet()
            val appended = ArrayList<String>()
            val merged = ArrayList<Pair<Node, String>>()
            val added = ArrayList<String>()
            for ((type, comps) in byType) {
                val tag = IfwXmlBuilder.tagName(type) ?: continue
                if (comps.isEmpty()) continue
                val names = comps.map { "$pkg/$it" }.filter { it !in existing }.distinct().sorted()
                if (names.isEmpty()) continue
                existing += names
                added += names
                val host = rules.children.firstOrNull { isOwnBlock(it, tag) }
                if (host != null) {
                    merged += host to blockText(tag, (blockNames(host) + names).sorted())
                } else {
                    appended += blockText(tag, names)
                }
            }
            if (added.isEmpty()) return Added(text, emptyList())
            var out = text
            if (appended.isNotEmpty()) {
                if (rules.selfClosing) {
                    out = out.replaceRange(
                        rules.start, rules.end, "<rules>\n  " + appended.joinToString("\n  ") + "\n</rules>",
                    )
                } else {
                    // 紧跟最后一个规则块之后（没有规则块则紧跟 <rules>）——规范文件下与整文件重建逐字节一致
                    val pos = rules.children.lastOrNull()?.end ?: rules.openEnd
                    out = out.replaceRange(pos, pos, "\n  " + appended.joinToString("\n  "))
                }
            }
            // 并入的块都在追加点之前；从后往前替换，前面的位置不漂移
            merged.sortedByDescending { it.first.start }.forEach { (node, repl) ->
                out = out.replaceRange(node.start, node.end, repl)
            }
            return Added(out, added)
        }

        /** [text] 为 null = 删完以后文件里没有规则了，调用方删除文件。
         *  [skipped] = 因所在规则块带条件而没动的组件（类名）。 */
        data class Edit(val text: String?, val removed: Set<String>, val skipped: Set<String>)

        /** 移除 [components]（类名）对应的条目。只在两种块里动条目：子节点全是 component-filter 的规则块
         *  （删完空了就整块删除）；带条件的规则块（含 intent-filter 等）只在不清空其组件清单时才删——
         *  清空后条件会放大成“拦截该类型的全部组件”。其余内容一字不改。 */
        fun remove(pkg: String, components: Set<String>): Edit {
            val prefix = "$pkg/"
            val hit = filters().filter { n ->
                val full = attrValue(n.attrs, "name")
                full != null && full.startsWith(prefix) && full.removePrefix(prefix) in components
            }
            if (hit.isEmpty()) return Edit(text, emptySet(), emptySet())
            val removed = LinkedHashSet<String>()
            val skipped = LinkedHashSet<String>()
            val spans = ArrayList<IntRange>()
            val gone = HashSet<Node>()
            for ((block, fs) in hit.groupBy { parentOf[it]!! }) {
                val all = block.children.filter { it.name == "component-filter" }
                val pure = block.children.all { it.name == "component-filter" }
                val rest = all.filter { it !in fs }
                if (rest.isEmpty() && !pure) {
                    fs.forEach { clsOf(it)?.let { c -> skipped += c } }
                    continue
                }
                fs.forEach { clsOf(it)?.let { c -> removed += c } }
                if (rest.isEmpty()) {
                    gone += block
                    spans += (prevSibling(block)?.end ?: rules.openEnd) until block.end
                } else {
                    fs.forEach { f -> spans += (prevSibling(f)?.end ?: block.openEnd) until f.end }
                }
            }
            val out = splice(text, spans)
            return Edit(if (rules.children.all { it in gone }) null else out, removed, skipped)
        }

        /** 本工具写出的 <receiver> 规则块（0.35.0 及以前）：改名后与为本工具格式生成的块逐字节相同才算。
         *  别的工具写的 <receiver> 块不动——它们在系统上同样不生效，但不是本工具的条目 */
        fun hasLegacyReceiverRules(): Boolean = legacyReceiverBlocks().isNotEmpty()

        /** 把本工具写出的旧 <receiver> 规则块改名为系统认的 <broadcast>：只换开始、结束标签里的名字，
         *  其余原文一字不动。接收器规则从此真正生效。
         *  两个名字不等长（8 → 9），每换一处后面的位置都会挪：同一块先换闭合标签（靠后）再换开始标签，
         *  多个块从后往前。 */
        fun migrateReceiverRules(): String {
            val sb = StringBuilder(text)
            for (n in legacyReceiverBlocks().sortedByDescending { it.start }) {
                if (!n.selfClosing) sb.replace(n.end - 1 - "receiver".length, n.end - 1, "broadcast")
                sb.replace(n.start + 1, n.start + 1 + "receiver".length, "broadcast")
            }
            return sb.toString()
        }

        private fun legacyReceiverBlocks(): List<Node> {
            val out = ArrayList<Node>()
            fun walk(n: Node) {
                n.children.forEach { if (it.name == "receiver" && isOwnBlock(it, "broadcast")) out += it; walk(it) }
            }
            walk(rules)
            return out
        }
    }

    /** 解析规则文件原文；结构认不出来返回 null */
    fun parse(text: String): Doc? {
        val root = scan(text) ?: return null
        if (root.name != "rules") return null
        return Doc(text, root)
    }

    /** 本工具写一个规则块的原文：buildByTag 的产物去掉头尾与行首缩进（缩进在块之前的空白里，
     *  不属于块自己的原文） */
    private fun blockText(tag: String, names: List<String>): String {
        // buildByTag 的键是组件类型（接收器 → broadcast 标签），这里按标签取
        val type = if (tag == "broadcast") "receiver" else tag
        return IfwXmlBuilder.buildByTag(mapOf(type to names.toSet())).orEmpty()
            .removePrefix(HEADER + "  ").removeSuffix(FOOTER)
    }

    /** 删除若干区间（先排序、合并相接与重叠的） */
    private fun splice(text: String, spans: List<IntRange>): String {
        val merged = ArrayList<IntRange>()
        spans.sortedBy { it.first }.forEach { s ->
            val last = merged.lastOrNull()
            if (last != null && s.first <= last.last + 1) merged[merged.lastIndex] = last.first..maxOf(last.last, s.last)
            else merged += s
        }
        val sb = StringBuilder(text.length)
        var at = 0
        for (s in merged) {
            sb.append(text, at, s.first)
            at = s.last + 1
        }
        sb.append(text, at, text.length)
        return sb.toString()
    }

    /** 逐字符扫描出元素树：每个节点记住自己在原文里的起止位置（原文的切片即节点全文）。
     *  注释、CDATA、处理指令、DOCTYPE 跳过；标签之间的文本不建节点。任何不配对都返回 null。 */
    private fun scan(text: String): Node? {
        val n = text.length
        var i = 0
        val stack = ArrayList<Node>()
        var root: Node? = null
        while (i < n) {
            if (text[i] != '<') {
                i++
                continue
            }
            when {
                text.startsWith("<!--", i) -> {
                    val j = text.indexOf("-->", i + 4)
                    if (j < 0) return null
                    i = j + 3
                }
                text.startsWith("<![CDATA[", i) -> {
                    val j = text.indexOf("]]>", i + 9)
                    if (j < 0) return null
                    i = j + 3
                }
                text.startsWith("<?", i) -> {
                    val j = text.indexOf("?>", i + 2)
                    if (j < 0) return null
                    i = j + 2
                }
                text.startsWith("<!", i) -> {
                    val j = text.indexOf('>', i + 2)
                    if (j < 0) return null
                    i = j + 1
                }
                text.startsWith("</", i) -> {
                    val j = text.indexOf('>', i + 2)
                    if (j < 0) return null
                    if (stack.isEmpty()) return null
                    val top = stack.removeAt(stack.lastIndex)
                    if (top.name != text.substring(i + 2, j).trim()) return null
                    top.end = j + 1
                    i = j + 1
                }
                else -> {
                    var k = i + 1
                    while (k < n && !text[k].isWhitespace() && text[k] != '>' && text[k] != '/') k++
                    val name = text.substring(i + 1, k)
                    if (name.isEmpty() || !(name[0].isLetter() || name[0] == '_' || name[0] == ':')) return null
                    // 引号里的 “>” 不算标签结束
                    var j = k
                    var quote = ' '
                    while (j < n) {
                        val c = text[j]
                        if (quote != ' ') {
                            if (c == quote) quote = ' '
                        } else when (c) {
                            '"', '\'' -> quote = c
                            '>' -> break
                        }
                        j++
                    }
                    if (j >= n) return null
                    val selfClosing = j > k && text[j - 1] == '/'
                    val node = Node(
                        name, i, j + 1, j + 1,
                        text.substring(k, if (selfClosing) j - 1 else j).trim(), selfClosing,
                    )
                    val parent = stack.lastOrNull()
                    if (parent == null) {
                        if (root != null) return null
                        root = node
                    } else {
                        parent.children.add(node)
                    }
                    if (!selfClosing) stack.add(node)
                    i = j + 1
                }
            }
        }
        return if (stack.isEmpty()) root else null
    }

    /** 属性串里某个属性的值（单双引号都认；没有 = null） */
    private fun attrValue(attrs: String, key: String): String? {
        var i = 0
        val n = attrs.length
        while (i < n) {
            while (i < n && attrs[i].isWhitespace()) i++
            var k = i
            while (k < n && !attrs[k].isWhitespace() && attrs[k] != '=') k++
            val name = attrs.substring(i, k)
            while (k < n && attrs[k].isWhitespace()) k++
            if (k < n && attrs[k] == '=') {
                k++
                while (k < n && attrs[k].isWhitespace()) k++
                if (k < n && (attrs[k] == '"' || attrs[k] == '\'')) {
                    val close = attrs.indexOf(attrs[k], k + 1)
                    if (close < 0) return null
                    if (name == key) return attrs.substring(k + 1, close)
                    k = close + 1
                } else {
                    val v = k
                    while (k < n && !attrs[k].isWhitespace()) k++
                    if (name == key) return attrs.substring(v, k)
                }
            }
            i = maxOf(k, i + 1)
        }
        return null
    }
}
