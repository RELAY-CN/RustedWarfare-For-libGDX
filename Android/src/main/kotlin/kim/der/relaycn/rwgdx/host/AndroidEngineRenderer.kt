package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.zx.gameFramework.m.fi
import kim.der.relaycn.rwframework.ui.*

/** 绘制适配必须显式提供；未完成 m.fi 接入时禁止悄悄回退旧 GL 引擎。 */
interface AndroidEngineRenderer : AutoCloseable {
    val renderer: fi
    fun resize(width: Int, height: Int)
    fun beginFrame()
    fun endFrame()
    fun resume()
    fun releaseGraphics()
}
