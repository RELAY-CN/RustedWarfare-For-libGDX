package kim.der.relaycn.rwgdx.graphics

/** 平台适配层将 Android Paint 转为此 DTO；核心不依赖 Android 类。 */
data class GdxPaint(
    var color: Int = -1,
    var strokeWidth: Float = 1f,
    var style: Style = Style.FILL,
    var textSize: Float = 16f,
    var align: Align = Align.LEFT,
    var filtered: Boolean = true,
    var additive: Boolean = false
) {
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Align { LEFT, CENTER, RIGHT }
}
