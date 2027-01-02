package kim.der.relaycn.rwgdx.ui

import kotlin.math.roundToInt

/** 原版文档与窗口的等比映射。移动菜单没有桌面页面的尺寸下限，初始按窗口像素布局。 */
class OriginalViewport {
    private var minWidth = 0f
    private var minHeight = 0f

    /** 一个窗口像素对应的文档像素数。 */
    var scale = 1f
        private set

    /** 最近一次布局的文档宽度。 */
    var width = 0
        private set

    /** 最近一次布局的文档高度。 */
    var height = 0
        private set

    /** 新桌面文档先使用主菜单的最小尺寸，再由页面的 onshow 脚本覆盖。 */
    fun reset() {
        minWidth = 800f
        minHeight = 600f
    }

    /** 校验原版 setPageMinWidthAndHeight 脚本的两项参数，失败时保留当前页面的下限。 */
    fun setMinimum(args: List<Any?>) {
        require(args.size == 2 && args.all { it is Double && it.toFloat().isFinite() && it.toFloat() > 0f })
        minWidth = (args[0] as Double).toFloat()
        minHeight = (args[1] as Double).toFloat()
    }

    /** 只在窗口容纳不下当前文档时缩小显示，两轴使用同一比例。 */
    fun resize(windowWidth: Int, windowHeight: Int) {
        require(windowWidth > 0 && windowHeight > 0)
        scale = maxOf(1f, minWidth / windowWidth, minHeight / windowHeight)
        width = (windowWidth * scale).roundToInt()
        height = (windowHeight * scale).roundToInt()
    }

    /** 转换指针坐标，保留窗口外的移出事件。 */
    fun coordinate(pixel: Int) = (pixel * scale).toInt()
}
