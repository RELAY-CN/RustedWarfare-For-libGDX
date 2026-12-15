package kim.der.relaycn.rwgdx.ui

import com.badlogic.gdx.Input.Keys
import kim.der.relaycn.rwframework.ui.GameContentSnapshot
import java.util.Locale

/** 文本输入保留平台无关键名，拒绝空键和重复修饰键。 */
object GameUiKeyBinding {
    /** 原版按键配置使用名称。标点的显示字符不能直接用于读写配置。 */
    fun keyName(code: Int): String? = when (code) {
        Keys.COMMA -> "COMMA"
        Keys.PERIOD -> "PERIOD"
        Keys.SLASH -> "SLASH"
        Keys.BACKSLASH -> "BACKSLASH"
        Keys.LEFT_BRACKET -> "LEFT_BRACKET"
        Keys.RIGHT_BRACKET -> "RIGHT_BRACKET"
        Keys.APOSTROPHE -> "APOSTROPHE"
        Keys.GRAVE -> "GRAVE"
        Keys.SEMICOLON -> "SEMICOLON"
        Keys.MINUS -> "MINUS"
        Keys.EQUALS -> "EQUALS"
        Keys.PLUS -> "PLUS"
        Keys.AT -> "AT"
        Keys.END -> "MOVE_END"
        Keys.PRINT_SCREEN -> "SYSRQ"
        Keys.PAUSE -> "BREAK"
        Keys.NUM_LOCK -> "NUMPADLOCK"
        in Keys.NUMPAD_0..Keys.NUMPAD_9 -> "NUMPAD${code - Keys.NUMPAD_0}"
        Keys.NUMPAD_DIVIDE -> "NUMPADDIVIDE"
        Keys.NUMPAD_MULTIPLY -> "NUMPADMULTIPLY"
        Keys.NUMPAD_SUBTRACT -> "NUMPADSUBTRACT"
        Keys.NUMPAD_ADD -> "NUMPADADD"
        Keys.NUMPAD_DOT -> "NUMPADDOT"
        Keys.NUMPAD_COMMA -> "NUMPADCOMMA"
        Keys.NUMPAD_ENTER -> "NUMPADENTER"
        Keys.NUMPAD_EQUALS -> "NUMPADEQUALS"
        Keys.NUMPAD_LEFT_PAREN -> "NUMPADLEFT_PAREN"
        Keys.NUMPAD_RIGHT_PAREN -> "NUMPADRIGHT_PAREN"
        Keys.UNKNOWN -> null
        else -> Keys.toString(code)?.uppercase(Locale.ROOT)?.replace(' ', '_')
    }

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
