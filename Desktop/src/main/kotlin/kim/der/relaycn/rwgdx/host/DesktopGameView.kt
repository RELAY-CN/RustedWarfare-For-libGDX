package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Gdx
import com.corrodinggames.rts.appFramework.f
import com.corrodinggames.rts.appFramework.g
import com.corrodinggames.rts.appFramework.m as PointerState
import com.corrodinggames.rts.gameFramework.m.a
import com.corrodinggames.rts.gameFramework.m.l
import com.corrodinggames.rts.gameFramework.m.n as EmptyCanvas

/** 画面由宿主线程直接绘制；原版 view 只保留输入与菜单桥接。 */
class DesktopGameView(private val menu: g) : f {
    val pointer = PointerState()
    private val canvas = EmptyCanvas()
    override fun a() = Unit
    override fun a(value: Boolean) = Unit
    override fun b() = true
    override fun c() = false
    override fun d(): a? = null
    override fun e() = false
    override fun f() = Gdx.graphics.isFullscreen
    override fun g(): Any? = null
    override fun h() = Unit
    override fun i() = menu
    override fun j() = Unit
    override fun k() = pointer
    override fun a(delta: Float, millis: Int) = Unit
    override fun b(delta: Float, millis: Int) = Unit
    override fun l() = Unit
    override fun b(draw: Boolean): l = canvas
    override fun a(canvas: l, draw: Boolean) = Unit
    override fun m() = Unit
    override fun n() = true
}
