package kim.der.relaycn.rwgdx.graphics

/** 平台适配层将 Android Paint 转为此 DTO；核心不依赖 Android 类。 */
data class GdxPaint(
    /** ARGB 颜色。 */
    var color: Int = -1,
    /** 线条宽度。 */
    var strokeWidth: Float = 1f,
    /** 图形绘制样式。 */
    var style: Style = Style.FILL,
    /** 文本字号。 */
    var textSize: Float = 16f,
    /** 文本水平对齐方式。 */
    var align: Align = Align.LEFT,
    /** 是否使用线性纹理过滤。 */
    var filtered: Boolean = true,
    /** 是否使用加法混合。 */
    var additive: Boolean = false
) {
    /** 图形填充样式。 */
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    /** 文本水平对齐方式。 */
    enum class Align { LEFT, CENTER, RIGHT }
}
