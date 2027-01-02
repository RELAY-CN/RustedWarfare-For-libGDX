package kim.der.relaycn.rwgdx.originalrml

import kotlin.math.roundToInt

private val media = Regex("""@media\s*\(max-height:\s*(\d+)dp\)\s*\{((?:[^{}]|\{[^{}]*\})*)\}""")
private val units = Regex("""(\d+(?:\.\d+)?)(dp|vw|vh)\b""")
private val sprite = Regex("""@spritesheet\s+[\w-]+\s*\{([^}]*)\}""")
private val shadow = Regex("""font-effect:\s*shadow\((\S+) (\S+) (\S+)\);""")
private val gradient = Regex("""decorator:\s*vertical-gradient\(#([0-9a-fA-F]{8}) #([0-9a-fA-F]{8})\);""")

/** libRocket 1.3 在解析阶段只识别绝对像素。沿用移动样式中的布局、紧凑屏断点与九宫格切点。 */
internal fun rocketStyle(source: String, width: Int, height: Int, density: Float): String {
    var style = media.replace(source) { rule ->
        if (height <= rule.groupValues[1].toInt() * density) rule.groupValues[2] else ""
    }
    // 绝对定位的列表在旧引擎中不能二次回流。绝对定位的 auto 宽度也会占满一行。
    style += """
        .list { overflow-y: scroll; }
        .version { text-align: right; }
        .save { width: 40dp; }
        .range sliderbar { margin-top: 0; border-top: 8dp #0000; border-bottom: 9dp #0000; }
    """
    style = units.replace(style) { unit ->
        val scale = when (unit.groupValues[2]) {
            "vw" -> width / 100f
            "vh" -> height / 100f
            else -> density
        }
        "${(unit.groupValues[1].toFloat() * scale).roundToInt()}px"
    }
    for (sheet in sprite.findAll(style)) {
        val fields = sheet.groupValues[1].split(';').filter(String::isNotBlank).associate {
            it.substringBefore(':').trim() to it.substringAfter(':').trim()
        }
        val outer = fields.keys.single { it.endsWith("-button") }
        val center = fields.keys.single { it.endsWith("-center") }
        val dimensions = fields.getValue(outer).split(' ')
        val origin = fields.getValue(center).split(' ')
        require(dimensions.take(2) == listOf("0px", "0px") && origin.drop(2) == listOf("1px", "1px")) {
            "移动按钮需要整图和 1×1 拉伸中心：$outer"
        }
        val x = origin[0].removeSuffix("px").toInt()
        val y = origin[1].removeSuffix("px").toInt()
        val box = tiledButton(fields.getValue("src"), x, y, dimensions[2], dimensions[3])
        style = style.replace(sheet.value, "").replace("decorator: ninepatch($outer, $center);", box)
    }
    // 旧引擎用双像素纹理的两个中心采样点插值，金属底图的 UV 则按视口尺寸重复。
    style = gradient.replace(style, "background-decorator: image; background-image: gradient-$1-$2 0 0.25 1 0.75;")
    return shadow.replace(style, "shadow-font-effect: shadow; shadow-offset: $1 $2; shadow-color: $3;")
        .replace("font-effect: none;", "shadow-font-effect: none;")
        .replace("decorator: image(drawable/metal.png repeat);",
            "background-decorator: image; background-image: drawable/metal.png 0px 0px ${width}px ${height}px;")
}

private fun tiledButton(image: String, x: Int, y: Int, width: String, height: String): String {
    val left = "${x}px"
    val top = "${y}px"
    val right = "${x + 1}px"
    val bottom = "${y + 1}px"
    return """
        background-decorator: tiled-box;
        background-top-left-image: $image 0px 0px $left $top;
        background-top-right-image: $image $right 0px $width $top;
        background-bottom-left-image: $image 0px $bottom $left $height;
        background-bottom-right-image: $image $right $bottom $width $height;
        background-left-image: $image stretch 0px $top $left $bottom;
        background-right-image: $image stretch $right $top $width $bottom;
        background-top-image: $image stretch $left 0px $right $top;
        background-bottom-image: $image stretch $left $bottom $right $height;
        background-center-image: $image stretch $left $top $right $bottom;
    """.trimIndent()
}
