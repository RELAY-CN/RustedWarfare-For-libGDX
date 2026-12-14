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
    enum class Style {
        /** 仅填充图形内部。 */
        FILL,
        /** 仅按画笔线宽描绘轮廓。 */
        STROKE,
        /** 先填充图形，再描绘轮廓。 */
        FILL_AND_STROKE
    }
    /** 文本水平对齐方式。 */
    enum class Align {
        /** 将文本左边缘对齐到给定横坐标。 */
        LEFT,
        /** 将文本的水平中心对齐到给定横坐标。 */
        CENTER,
        /** 将文本右边缘对齐到给定横坐标。 */
        RIGHT
    }
}
