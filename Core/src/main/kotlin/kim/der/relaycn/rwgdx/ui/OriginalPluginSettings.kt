package kim.der.relaycn.rwgdx.ui

import kim.der.relaycn.rwframework.ui.GameSetting
import kim.der.relaycn.rwframework.ui.SettingKind

/** 两个桌面渲染器共用原版表单的扩展字段。插件贡献使用命名空间，原版字段由原文档提供。 */
fun originalPluginSettings(settings: List<GameSetting>): String = buildString {
    for (field in settings) {
        if ('.' !in field.id) continue
        val id = escapeRml(field.id)
        val label = """<label for="$id" class="needsUnicodeFont">${escapeRml(field.title)}</label>"""
        when (field.kind) {
            SettingKind.CHOICE -> {
                append("""<div class="selectDiv wide">$label<select id="$id" data-settings="">""")
                for (choice in field.choices) {
                    val value = escapeRml(choice)
                    append("""<option value="$value">$value</option>""")
                }
                append("</select></div>")
            }
            SettingKind.BOOLEAN -> append("""<div class="checkboxDiv"><input type="checkbox" id="$id" data-settings=""/>$label</div>""")
            SettingKind.TEXT, SettingKind.NUMBER -> append("""<div class="inputDiv">$label<input type="text" id="$id" data-settings=""/></div>""")
        }
    }
}

/** 将外部文本作为 RML 文本或带引号的属性值插入，阻止原版翻译器二次解释表达式。 */
fun escapeRml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;").replace("\${", "&#36;{")
