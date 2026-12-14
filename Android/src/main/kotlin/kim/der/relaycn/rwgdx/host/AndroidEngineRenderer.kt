package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.gameFramework.m.fi
import kim.der.relaycn.rwframework.ui.*

/** 绘制适配必须显式提供；未完成 m.fi 接入时禁止悄悄回退旧 GL 引擎。 */
interface AndroidEngineRenderer : AutoCloseable {
    /** 注入原版引擎的绘图接口。 */
    val renderer: fi
    /** 在 GL 线程更新逻辑画布宽高。 */
    fun resize(width: Int, height: Int)
    /** 开始由宿主驱动的一帧，重置绘图状态。 */
    fun beginFrame()
    /** 结束当前帧，保存后续恢复绘制所需的图像内容。 */
    fun endFrame()
    /** 在可用的 GL 上下文中恢复绘制资源。 */
    fun resume()
    /** 释放当前 Activity 对应的图形资源，保留重新挂载所需的数据。 */
    fun releaseGraphics()
}
