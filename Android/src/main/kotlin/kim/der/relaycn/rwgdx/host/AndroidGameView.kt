package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.zx.appFramework.InGameActivity
import com.corrodinggames.rts.zx.appFramework.ab
import com.corrodinggames.rts.zx.appFramework.en
import com.corrodinggames.rts.zx.appFramework.ep
import com.corrodinggames.rts.zx.gameFramework.m.a
import com.corrodinggames.rts.zx.gameFramework.m.l

/** 仅提供引擎状态与触摸快照；不创建 Android View 或第二个绘制线程。 */
class AndroidGameView(private val resize: () -> Unit, private val canvas: () -> l) : ab {
    private val touch = ep()
    private val pointers = linkedMapOf<Int, Pair<Float, Float>>()
    private val sync = Any()
    private val pointerIds = en::class.java.getMethod("a")
    private var paused = false
    private var surface = true
    private var acquiredCanvas: l? = null

    fun pointer(id: Int, x: Float, y: Float, down: Boolean) {
        require(id >= 0)
        if (down) {
            if (id !in pointers && pointers.size >= touch.b.size) return
            pointers[id] = x to y
        } else pointers.remove(id)
        publishTouch()
    }

    fun clearTouches() { pointers.clear(); publishTouch(); touch.p = false; touch.q = 0 }

    private fun publishTouch() {
        // ep.a 重置单点的缓存；再填充稠密数组，避免 pointer id 直接充当数组下标。
        val first = pointers.values.firstOrNull()
        touch.a(first?.first ?: touch.b[0], first?.second ?: touch.c[0], first != null)
        touch.a = pointers.size
        val ids = pointerIds.invoke(null) as IntArray
        pointers.entries.forEachIndexed { index, entry ->
            touch.b[index] = entry.value.first
            touch.c[index] = entry.value.second
            ids[index] = entry.key
        }
        if (pointers.isNotEmpty()) { touch.q = pointers.size; touch.p = true }
    }

    override fun getCurrTouchPoint() = touch
    override fun getGameThreadSync() = sync
    override fun getSurfaceExists() = surface
    override fun isPaused() = paused
    override fun isFullscreen() = true
    override fun getDirectSurfaceRendering() = true
    override fun usingBasicDraw() = false
    override fun getInGameActivity(): InGameActivity? = null
    override fun setInGameActivity(activity: InGameActivity?) { require(activity == null) }
    override fun getRenderer(): a? = null
    override fun getNewCanvasLock(direct: Boolean): l {
        check(acquiredCanvas == null) { "Canvas is already acquired" }
        return canvas().also { acquiredCanvas = it }
    }
    override fun unlockAndReturnCanvas(canvas: l?, direct: Boolean) {
        check(canvas === acquiredCanvas) { "Returning a canvas owned by another renderer" }
        canvas?.a(false)
        // 原引擎仍会借用画布；交换缓冲区由 libGDX 的帧生命周期统一负责。
        acquiredCanvas = null
    }
    override fun onParentPause() { paused = true; clearTouches() }
    override fun onParentResume() { paused = false; surface = true }
    override fun onParentStart() { surface = true }
    override fun onParentStop() { surface = false; clearTouches() }
    override fun onParentWindowFocusChanged(focused: Boolean) { if (!focused) clearTouches() }
    override fun onReplacedByAnotherView() { surface = false; clearTouches() }
    override fun updateResolution() = resize()
    override fun drawStarting(delta: Float, millis: Int) = Unit
    override fun drawCompleted(delta: Float, millis: Int) = Unit
    override fun flushCanvas() = Unit
    override fun forceSurfaceUnlockWorkaround() = Unit
}
