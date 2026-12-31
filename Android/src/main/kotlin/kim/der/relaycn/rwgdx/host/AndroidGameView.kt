package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.appFramework.InGameActivity
import com.corrodinggames.rts.appFramework.ac
import com.corrodinggames.rts.appFramework.eq
import com.corrodinggames.rts.gameFramework.m.a
import com.corrodinggames.rts.gameFramework.m.l

/** 仅提供引擎状态与触摸快照；不创建 Android View 或第二个绘制线程。 */
class AndroidGameView(private val resize: () -> Unit, private val canvas: () -> l) : ac {
    private val touch = eq()
    private val pointers = linkedMapOf<Int, Pair<Float, Float>>()
    private val sync = Any()
    private var paused = false
    private var surface = true
    private var acquiredCanvas: l? = null
    private var menu: InGameActivity? = null

    /** 只有已接受的按下才能产生后续移动，失焦或超出容量的手指不会重新激活。 */
    fun hasPointer(id: Int) = id in pointers

    /** 按非负指针 ID 更新或移除触点，达到容量后忽略新增触点，已有触点仍可移动。 */
    fun pointer(id: Int, x: Float, y: Float, down: Boolean) {
        require(id >= 0)
        if (down) {
            if (id !in pointers && pointers.size >= touch.b.size) return
            pointers[id] = x to y
        } else {
            if (pointers.remove(id) == null) return
            if (pointers.isEmpty()) {
                touch.b[0] = x
                touch.c[0] = y
            }
        }
        publishTouch()
    }

    /** 清空全部触点，重置原版引擎保存的按下状态和触点计数。 */
    fun clearTouches() { pointers.clear(); publishTouch(); touch.p = false; touch.q = 0 }

    private fun publishTouch() {
        // 原版 eq.a(x,y,down) 会写入鼠标次键。触屏只发布引擎逐帧读取的触点数组。
        touch.n = pointers.isNotEmpty()
        touch.a = pointers.size
        pointers.entries.forEachIndexed { index, entry ->
            touch.b[index] = entry.value.first
            touch.c[index] = entry.value.second
        }
        // p/q 由引擎在帧尾复位，保留同一帧内已经抬起的轻触。
        if (touch.n) { touch.q = touch.a; touch.p = true }
    }

    /** 返回原版引擎读取的可变触摸对象，后续输入会原地更新它。 */
    override fun getCurrTouchPoint() = touch
    /** 返回本视图生命周期内共用的游戏线程同步对象。 */
    override fun getGameThreadSync() = sync
    /** 返回宿主记录的绘制表面可用状态。 */
    override fun getSurfaceExists() = surface
    /** 返回宿主最近一次暂停或恢复通知确定的状态。 */
    override fun isPaused() = paused
    /** 向原版引擎报告全屏模式。 */
    override fun isFullscreen() = true
    /** 告知引擎由宿主直接绘制到表面。 */
    override fun getDirectSurfaceRendering() = true
    /** 关闭原版基础绘制路径，使用宿主提供的帧画布。 */
    override fun usingBasicDraw() = false
    /** 引擎通过此入口构造并派发原版局内菜单。 */
    override fun getInGameActivity(): InGameActivity? = menu
    /** 菜单适配器仅在当前宿主存活期间有效。 */
    override fun setInGameActivity(activity: InGameActivity?) { menu = activity }
    /** 绘图接口由运行时直接注入，此处返回 null。 */
    override fun getRenderer(): a? = null
    /**
     * 从宿主借用当前帧画布，同一时刻仅允许一次借用。
     *
     * @throws IllegalStateException 前一块画布尚未归还
     */
    override fun getNewCanvasLock(direct: Boolean): l {
        check(acquiredCanvas == null) { "Canvas is already acquired" }
        return canvas().also { acquiredCanvas = it }
    }
    /**
     * 核对并归还借用的画布，缓冲区交换由宿主统一处理。
     *
     * @throws IllegalStateException 归还对象与借出的画布不同
     */
    override fun unlockAndReturnCanvas(canvas: l?, direct: Boolean) {
        check(canvas === acquiredCanvas) { "Returning a canvas owned by another renderer" }
        canvas?.a(false)
        // 原引擎仍会借用画布；交换缓冲区由 libGDX 的帧生命周期统一负责。
        acquiredCanvas = null
    }
    /** 标记暂停并清除触点，防止恢复后残留按压。 */
    override fun onParentPause() { paused = true; clearTouches() }
    /** 清除暂停标记并恢复绘制表面的可用状态。 */
    override fun onParentResume() { paused = false; surface = true }
    /** 标记绘制表面可用，保留当前暂停状态。 */
    override fun onParentStart() { surface = true }
    /** 标记绘制表面不可用并清除所有触点。 */
    override fun onParentStop() { surface = false; clearTouches() }
    /** 失去窗口焦点时清除触点。 */
    override fun onParentWindowFocusChanged(focused: Boolean) { if (!focused) clearTouches() }
    /** 视图被替换后停止报告可用表面并清除输入。 */
    override fun onReplacedByAnotherView() { surface = false; clearTouches() }
    /** 请求宿主按当前显示尺寸重新计算分辨率。 */
    override fun updateResolution() = resize()
    /** 由 libGDX 负责开始帧，忽略原版绘制开始通知。 */
    override fun drawStarting(delta: Float, millis: Int) = Unit
    /** 由 libGDX 负责结束帧，忽略原版绘制结束通知。 */
    override fun drawCompleted(delta: Float, millis: Int) = Unit
    /** 由渲染器提交绘制批次，此入口无需额外刷新。 */
    override fun flushCanvas() = Unit
    /** 没有独立的 Android Surface 锁需要强制释放。 */
    override fun forceSurfaceUnlockWorkaround() = Unit
}
