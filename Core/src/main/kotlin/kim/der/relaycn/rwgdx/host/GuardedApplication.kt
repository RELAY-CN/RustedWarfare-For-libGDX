package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.InputProcessor
import kim.der.relaycn.rwgdx.plugin.HostResources

/** 在渲染线程最外层接住应用错误，等待输入或 JNI 分发返回后再释放游戏资源。 */
abstract class GuardedApplication : ApplicationAdapter() {
    private var failure: Throwable? = null
    private var screen: CrashScreen? = null
    private var released = false

    /** 初始化游戏资源，失败后仍可能调用 [disposeGame] 清理已取得的部分资源。 */
    protected abstract fun createGame()
    /** 绘制正常游戏帧，宿主记录首个失败后停止调用。 */
    protected abstract fun renderGame()
    /** 在宽高均为正值时调整游戏视口和布局。 */
    protected abstract fun resizeGame(width: Int, height: Int)
    /** 在宿主暂停时挂起游戏并处理仍被占用的输入。 */
    protected abstract fun pauseGame()
    /** 在宿主恢复时重新启用游戏需要的资源。 */
    protected abstract fun resumeGame()
    /** 释放游戏占用的资源，正常退出和转入错误画面共用这一次清理。 */
    protected abstract fun disposeGame()

    /** 只在原应用的 GL 线程执行。发生错误后，已排队的游戏回调不再访问旧状态。 */
    fun guarded(action: Runnable) = runGuarded { action.run() }

    private inline fun runGuarded(action: () -> Unit) {
        if (released || failure != null) return
        try {
            action()
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            failure = error
            Gdx.app.error("GameHost", "游戏运行失败", error)
            Gdx.graphics.requestRendering()
        }
    }

    /** 在渲染线程初始化游戏，记录可处理的异常并请求绘制错误画面。 */
    final override fun create() = guarded { createGame() }
    /** 忽略非正尺寸，优先调整已显示的错误画面，否则通知游戏调整布局。 */
    final override fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        screen?.resize(width, height) ?: guarded { resizeGame(width, height) }
    }
    /** 正常时绘制游戏。捕获错误后先释放一次游戏资源，随后逐帧绘制错误画面。 */
    final override fun render() {
        runGuarded { renderGame() }
        val error = failure ?: return
        if (screen == null) {
            try { releaseGame() } catch (cleanup: Throwable) {
                if (cleanup is VirtualMachineError || cleanup is ThreadDeath) throw cleanup
                if (cleanup !== error) error.addSuppressed(cleanup)
                Gdx.app.error("GameHost", "清理失败", cleanup)
            }
            screen = CrashScreen(error)
        }
        screen!!.draw()
    }
    /** 仅在游戏尚未释放且没有记录错误时转交暂停通知。 */
    final override fun pause() = guarded { pauseGame() }
    /** 仅在游戏尚未释放且没有记录错误时转交恢复通知。 */
    final override fun resume() = guarded { resumeGame() }
    private fun releaseGame() {
        if (released) return
        released = true
        disposeGame()
    }
    /** 依次清理游戏与错误画面，已经释放的游戏资源不会重复清理。 */
    final override fun dispose() {
        HostResources.close({ releaseGame() }, { screen?.close(); screen = null })
    }

    /** libGDX 在 render() 之前分发输入，因此输入回调需要同一层保护。 */
    fun protect(input: InputProcessor): InputProcessor = object : InputProcessor {
        private inline fun dispatch(crossinline event: () -> Boolean): Boolean {
            var handled = true
            runGuarded { handled = event() }
            return handled
        }
        override fun keyDown(keycode: Int) = dispatch { input.keyDown(keycode) }
        override fun keyUp(keycode: Int) = dispatch { input.keyUp(keycode) }
        override fun keyTyped(character: Char) = dispatch { input.keyTyped(character) }
        override fun touchDown(x: Int, y: Int, pointer: Int, button: Int) = dispatch { input.touchDown(x, y, pointer, button) }
        override fun touchUp(x: Int, y: Int, pointer: Int, button: Int) = dispatch { input.touchUp(x, y, pointer, button) }
        override fun touchCancelled(x: Int, y: Int, pointer: Int, button: Int) = dispatch { input.touchCancelled(x, y, pointer, button) }
        override fun touchDragged(x: Int, y: Int, pointer: Int) = dispatch { input.touchDragged(x, y, pointer) }
        override fun mouseMoved(x: Int, y: Int) = dispatch { input.mouseMoved(x, y) }
        override fun scrolled(x: Float, y: Float) = dispatch { input.scrolled(x, y) }
    }
}
