package kim.der.relaycn.rwgdx.ui

import kim.der.relaycn.rwframework.ui.GameContentSnapshot
import java.util.Locale

/** 文本输入保留平台无关键名，拒绝空键和重复修饰键。 */
object GameUiKeyBinding {
    /**
     * 解析以加号分隔的快捷键，忽略大小写和各部分两侧的空白。
     *
     * @throws IllegalArgumentException 出现空项、重复项、未知修饰键或格式无效的主键名
     */
    fun parse(value: String): GameContentSnapshot.KeyStroke {
        val parts = value.trim().uppercase(Locale.ROOT).split('+').map { it.trim() }
        require(parts.all { it.isNotEmpty() } && parts.distinct().size == parts.size) { "请输入按键，例如 CTRL+SHIFT+A" }
        val modifiers = parts.dropLast(1)
        require(modifiers.all { it in setOf("CTRL", "ALT", "SHIFT") }) { "支持的修饰键为 CTRL、ALT、SHIFT" }
        val key = parts.last()
        require(key !in setOf("CTRL", "ALT", "SHIFT") && key.matches(Regex("[A-Z0-9_]+"))) { "请输入有效的按键名称" }
        return GameContentSnapshot.KeyStroke(key, "CTRL" in modifiers, "ALT" in modifiers, "SHIFT" in modifiers)
    }

    /** 按 CTRL、ALT、SHIFT、主键的顺序拼接，空绑定显示为“未绑定”。 */
    fun format(stroke: GameContentSnapshot.KeyStroke?): String = stroke?.let {
        listOfNotNull(if (it.control) "CTRL" else null, if (it.alt) "ALT" else null, if (it.shift) "SHIFT" else null, it.key).joinToString("+")
    } ?: "未绑定"
}
