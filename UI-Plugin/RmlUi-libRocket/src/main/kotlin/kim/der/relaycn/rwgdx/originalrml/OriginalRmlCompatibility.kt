package kim.der.relaycn.rwgdx.originalrml

import kim.der.relaycn.rwframework.ui.GameClient
import kim.der.relaycn.rwgdx.ui.escapeRml
import kim.der.relaycn.rwgdx.ui.multiplayerDocument
import kim.der.relaycn.rwgdx.ui.originalPluginSettings

// ICU 会拒绝未转义的右花括号。只在文档文本中求值，跳过原版保留的注释示例。
private val expression = Regex("\\$\\{([^}]+)\\}")
private val styleBlock = Regex("(?s)<style>(.*?)</style>")
private val cssRule = Regex("([^{}]+)\\{([^{}]*)\\}")
private val button = Regex("<button\\b([^>]*)>(?:<p>)?([^<]+)")
private val checkboxLabel = Regex("""(<input type="checkbox"[^>]*?)>(<label\b[^>]*>.*?</label>)</input>""")
private val classAttribute = Regex("""\s(_?class)="([^"]*)"""")

internal fun originalDocument(source: String, client: GameClient, resolve: (String) -> String): String {
    val text = source.replace(Regex("(?s)<!--.*?-->"), "")
        .replace(styleBlock) { "<style>" + originalStyle(it.groupValues[1]) + "</style>" }
        // RmlUi 将嵌套的文字画在勾选图标上。保留 label 的 for 关联，改为相邻元素。
        .replace(checkboxLabel, "$1/>$2")
        .replace("src=\"_IMG_\"", "data-map-src=\"_IMG_\"")
        .replace(" _src=", " src=")
        .replace(Regex("<body(?![^>]*\\bid=)"), "<body id=\"body\"")
    val expanded = expression.replace(text) { escapeRml(resolve(it.groupValues[1].trim())) }
    // 原版中文按钮使用独立字号。合并动态 class，避免解析后的 _class 覆盖已有样式。
    val markup = button.replace(expanded) { match ->
        val attributes = match.groupValues[1]
        val classes = classAttribute.findAll(attributes).map { it.groupValues[2] }.toMutableList()
        if (match.groupValues[2].any { it.code > 255 }) classes += "needsUnicodeFont"
        val names = classes.joinToString(" ").trim()
        val tag = "<button" + classAttribute.replace(attributes, "") +
            (if (names.isEmpty()) "" else " class=\"$names\"") + ">"
        tag + match.value.substringAfter('>')
    }
    if ("loadSettings()" in markup) {
        val fields = originalPluginSettings(client.snapshot().settings)
        if (fields.isNotEmpty()) return markup.replaceFirst("</form>", """<div class="group">$fields</div></form>""")
    }
    return multiplayerDocument(markup)
}

internal fun mapTemplate(markup: String) = markup.replace("data-map-src=", "src=")

/** 将原版 libRocket 的像素边界转换为 RmlUi 的精灵位置与尺寸。 */
private class OriginalSprites {
    private val sheets = linkedMapOf<String, MutableMap<String, String>>()
    private val base = mutableMapOf<String, Map<String, String>>()

    private fun sprite(image: String, bounds: List<Int>): String {
        val sprites = sheets.getOrPut(image) { linkedMapOf() }
        val (x, y, right, bottom) = bounds
        val rect = "${x}px ${y}px ${right - x}px ${bottom - y}px"
        return sprites.getOrPut(rect) { "rw-${image.substringBefore('.')}-${sprites.size}" }
    }

    fun sheets() = sheets.entries.joinToString("\n") { (image, entries) ->
        val sprites = entries.entries.joinToString("\n") { (rect, name) -> "$name: $rect;" }
        "@spritesheet rw-${image.substringBefore('.')} { src: $image; resolution: 1x;\n$sprites\n}\n"
    }

    fun decorator(selector: String, props: Map<String, String>): String {
        val root = selector.substringBefore(':')
        if (props.keys.any { it.endsWith("-decorator") }) base[root] = props
        val values = base[root].orEmpty() + props
        values["icon-image-src"]?.let { return "decorator: image($it);" }
        val prefix = if ("icon-decorator" in values) "icon" else "background"
        val type = values["$prefix-decorator"] ?: return ""
        // 房间背景用整张 drawable 平铺，没有图集坐标。
        values["$prefix-center-image-src"]?.let { return "decorator: image($it repeat);" }
        if (type == "image" && values["$prefix-image"]?.contains(' ') == false)
            return "decorator: image(${values.getValue("$prefix-image")});"
        fun bounds(key: String): List<Int> {
            val coords = pixels(values.getValue(key)).toMutableList()
            values["$key-s"]?.let { val (a, b) = pixels(it); coords[0] = a; coords[2] = b }
            values["$key-t"]?.let { val (a, b) = pixels(it); coords[1] = a; coords[3] = b }
            return coords
        }
        val key = if (type == "image") "$prefix-image" else "$prefix-center-image"
        val source = values.getValue(key)
        val image = source.substringBefore(' ').substringAfterLast(':')
        val center = bounds(key)
        if (type == "image") return "decorator: image(${sprite(image, center)});"
        val first = bounds(when (type) {
            "tiled-box" -> "background-top-left-image"
            "tiled-vertical" -> "background-top-image"
            else -> "background-left-image"
        })
        val last = when (type) {
            "tiled-box" -> bounds("background-bottom-right-image")
            "tiled-vertical" -> bounds("background-bottom-image")
            else -> if ("background-right-image" in values) bounds("background-right-image") else center
        }
        // 原版偶有零高中心切片。九宫格至少需要一行纹理。
        val inner = center.toMutableList()
        if (inner[3] == inner[1]) inner[3]++
        val outer = listOf(first[0], first[1], last[2], last[3])
        val tint = if ("alpha(" in source) {
            val alpha = source.substringAfter("alpha(").substringBefore(')').toFloat()
            "image-color: rgba(255,255,255,${(alpha * 255).toInt()});"
        } else ""
        return "decorator: ninepatch(${sprite(image, outer)}, ${sprite(image, inner)}, 1.0) border-box; $tint"
    }

    private fun pixels(value: String) = Regex("(\\d+)px").findAll(value).map { it.groupValues[1].toInt() }.toList()
}

internal fun originalStyle(source: String): String {
    val sprites = OriginalSprites()
    val text = source.replace(Regex("(?s)/\\*.*?\\*/"), "")
    val rules = cssRule.replace(text) { match ->
        val selector = match.groupValues[1].trim()
        val legacy = mutableMapOf<String, String>()
        val style = buildString {
            for (declaration in match.groupValues[2].split(';')) {
                val key = declaration.substringBefore(':').trim()
                val value = declaration.substringAfter(':', "").trim()
                if (value.isEmpty() || key == "font-charset" || key == "disabled" ||
                    key.startsWith("border-") && key.endsWith("-style")) continue
                if (selector == ".checkboxDiv" && key == "height") {
                    append("min-height: $value; clear: both; ")
                    continue
                }
                if (key.startsWith("header-") || key.startsWith("icon-") ||
                    key.startsWith("background-") && (key.contains("image") || key.endsWith("decorator"))) {
                    legacy[key] = value
                    continue
                }
                val converted = when {
                    key == "font-size" && value.toFloatOrNull() != null -> "${value}px"
                    key.startsWith("border") -> value.removeSuffix(" solid").removePrefix("solid ")
                    else -> value
                }
                append(if (key == "text-color") "color" else key)
                append(": $converted; ")
            }
            if (legacy.keys.any { it.startsWith("header-") }) {
                val color = legacy["header-color"] ?: "black"
                val offset = legacy["header-offset"] ?: "1px 1px"
                val width = legacy["header-width"] ?: "1px"
                if (legacy["header-font-effect"] == "shadow") append("font-effect: shadow($offset $color);")
                else append("font-effect: outline($width $color);")
            }
        }
        if (selector == ".menuCenter") ".menuCenterOuter { height: 100%; width: 100%; }\n"
        else if (legacy.keys.none { it.startsWith("icon-") || it.startsWith("background-") }) "$selector { $style }\n"
        else selector.split(',').joinToString("\n") {
            "${it.trim()} { $style ${sprites.decorator(it.trim(), legacy)} }\n"
        }
    }
    val layout = when {
        // 地图列表绝对定位，RmlUi 需要确定的父级尺寸才能计算百分比高度。
        "#mapScrollWrap" in text -> "body { width: 100%; } .panelMain { height: 100%; box-sizing: border-box; }"
        // 只有 RmlUi 支持视口单位，libRocket 沿用原文档的像素高度。
        ".chatAtSide .chatLogHistory" in text -> ".chatAtSide #chatLogHistory { min-height:32vh; max-height:43vh; word-break:break-word; }"
        else -> ""
    }
    return sprites.sheets() + rules + layout
}
