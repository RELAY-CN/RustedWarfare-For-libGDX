package kim.der.relaycn.rwgdx.ui

import kim.der.relaycn.rwframework.ui.GameContentSnapshot
import java.util.Locale

/** 文本输入保留平台无关键名，拒绝空键和重复修饰键。 */
object GameUiKeyBinding {
    fun parse(value: String): GameContentSnapshot.KeyStroke {
        val parts = value.trim().uppercase(Locale.ROOT).split('+').map { it.trim() }
        require(parts.all { it.isNotEmpty() } && parts.distinct().size == parts.size) { "请输入按键，例如 CTRL+SHIFT+A" }
        val modifiers = parts.dropLast(1)
        require(modifiers.all { it in setOf("CTRL", "ALT", "SHIFT") }) { "支持的修饰键为 CTRL、ALT、SHIFT" }
        val key = parts.last()
        require(key !in setOf("CTRL", "ALT", "SHIFT") && key.matches(Regex("[A-Z0-9_]+"))) { "请输入有效的按键名称" }
        return GameContentSnapshot.KeyStroke(key, "CTRL" in modifiers, "ALT" in modifiers, "SHIFT" in modifiers)
    }

    fun format(stroke: GameContentSnapshot.KeyStroke?): String = stroke?.let {
        listOfNotNull(if (it.control) "CTRL" else null, if (it.alt) "ALT" else null, if (it.shift) "SHIFT" else null, it.key).joinToString("+")
    } ?: "未绑定"
}
