package kim.der.relaycn.rwforlwjglc.compat

/**
 * 窗口或全屏使用的显示参数。
 *
 * @property width 模式宽度，单位为像素
 * @property height 模式高度，单位为像素
 * @property bitsPerPixel 每像素位数，桌面查询可能返回多位深标记
 * @property frequency 刷新率，单位为 Hz，桌面报告未知值时为零
 */
data class DisplayMode @JvmOverloads constructor(
    val width: Int,
    val height: Int,
    val bitsPerPixel: Int = 32,
    val frequency: Int = 60,
) {
    /** 兼容层允许请求任意模式的全屏，实际模式由窗口系统选择。 */
    fun isFullscreenCapable(): Boolean = true
    /** 按宽、高、色深和刷新率输出旧版显示模式文本。 */
    override fun toString(): String = "$width x $height x $bitsPerPixel @$frequency Hz"
}
