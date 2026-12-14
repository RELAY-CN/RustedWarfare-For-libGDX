package kim.der.relaycn.rwforlwjglc.compat

/**
 * 创建主窗口与离屏上下文时传给 GLFW 的帧缓冲提示。
 *
 * @property alpha 透明通道位数
 * @property depth 深度缓冲位数
 * @property stencil 模板缓冲位数
 * @property samples 每像素采样数，零表示不请求多重采样
 */
class PixelFormat @JvmOverloads constructor(
    @JvmField
    val alpha: Int = 8,
    @JvmField
    val depth: Int = 24,
    @JvmField
    val stencil: Int = 8,
    @JvmField
    val samples: Int = 0,
)
