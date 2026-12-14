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
    /** 宿主写入、引擎读取的同一份指针状态。 */
    val pointer = PointerState()
    private val canvas = EmptyCanvas()
    /** 引擎切换视图时由宿主管理窗口，此通知无需额外处理。 */
    override fun a() = Unit
    /** 忽略原版视图的布尔通知，窗口状态从 libGDX 读取。 */
    override fun a(value: Boolean) = Unit
    /** 允许引擎继续处理当前帧，窗口生命周期由桌面宿主管理。 */
    override fun b() = true
    /** 关闭由原版视图加锁并绘制表面的分支。 */
    override fun c() = false
    /** 引擎直接使用宿主的绘制接口，此处不附加原版渲染模式。 */
    override fun d(): a? = null
    /** 视图不单独维护暂停状态，固定返回 false。 */
    override fun e() = false
    /** 读取 libGDX 当前窗口的全屏状态。 */
    override fun f() = Gdx.graphics.isFullscreen
    /** 宿主线程直接绘制，无需向原版提供表面同步锁。 */
    override fun g(): Any? = null
    /** 空画布无需强制释放表面锁。 */
    override fun h() = Unit
    /** 返回构造时提供的菜单桥接对象。 */
    override fun i() = menu
    /** 忽略原版视图更新通知，窗口尺寸由宿主管理。 */
    override fun j() = Unit
    /** 直接返回宿主更新的指针对象，避免逐帧复制。 */
    override fun k() = pointer
    /** 帧开始由桌面宿主驱动，忽略原版开始通知。 */
    override fun a(delta: Float, millis: Int) = Unit
    /** 帧结束由桌面宿主驱动，忽略原版完成通知。 */
    override fun b(delta: Float, millis: Int) = Unit
    /** 由宿主渲染器负责提交批次，此处无需刷新。 */
    override fun l() = Unit
    /** 返回复用的空画布以满足原版接口，实际绘制由桌面渲染器完成。 */
    override fun b(draw: Boolean): l = canvas
    /** 接收原版归还画布的通知，空画布无需解锁。 */
    override fun a(canvas: l, draw: Boolean) = Unit
    /** 视图重新关联时无需单独建立绘图表面。 */
    override fun m() = Unit
    /** 选择引擎直接取得画布的绘制分支，跳过原版表面锁。 */
    override fun n() = true
}
