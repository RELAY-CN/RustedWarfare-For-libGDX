package kim.der.relaycn.rwgdx.graphics

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.utils.BufferUtils
import com.badlogic.gdx.utils.ScreenUtils
import kim.der.relaycn.rwframework.capture.CapturedFrame
import kim.der.relaycn.rwframework.capture.FrameCapture
import java.util.concurrent.Future
import java.util.concurrent.FutureTask

/** 每个宿主独享一个请求槽，插件可跨线程请求，只有宿主渲染线程能执行读回。 */
class GdxFrameCapture : FrameCapture, AutoCloseable {
    @Volatile private var pending: FutureTask<CapturedFrame>? = null
    private var paused = false
    private var closed = false

    @Synchronized
    override fun request(): Future<CapturedFrame> {
        check(!closed && !paused) { "Frame capture is inactive" }
        check(pending?.isDone != false) { "A frame capture is already pending" }
        val task = FutureTask { readFrame() }
        pending = task
        // 隐藏 Runnable，且不能让调用方通过 cancel(true) 中断宿主 GL 线程。
        return object : Future<CapturedFrame> by task {
            override fun cancel(mayInterruptIfRunning: Boolean) = task.cancel(false)
        }
    }

    /** UI 完成绘制后、交换缓冲区之前由渲染线程调用。 */
    fun endFrame() {
        val task = pending ?: return
        task.run()
        synchronized(this) {
            // 等待者可能已取走结果并在另一线程提交下一帧。
            if (pending === task) {
                pending = null
            }
        }
    }

    /** Surface 挂起后旧请求失效，防止恢复时交付另一场景的画面。 */
    @Synchronized
    fun pause() {
        paused = true
        pending?.cancel(false)
        pending = null
    }

    /** 恢复当前宿主接收请求的能力，已关闭的宿主不能重新启用。 */
    @Synchronized
    fun resume() {
        paused = false
    }

    @Synchronized
    override fun close() {
        closed = true
        pause()
    }

    private fun readFrame(): CapturedFrame {
        val graphics = checkNotNull(Gdx.graphics) { "No graphics context for frame capture" }
        val width = graphics.backBufferWidth
        val height = graphics.backBufferHeight
        check(width > 0 && height > 0 && width.toLong() * height <= Int.MAX_VALUE / 4) {
            "Invalid backbuffer size: ${width}x$height"
        }
        val gl = Gdx.gl
        val alignment = BufferUtils.newIntBuffer(1)
        gl.glGetIntegerv(GL20.GL_PACK_ALIGNMENT, alignment)
        try {
            val rgba = ScreenUtils.getFrameBufferPixels(0, 0, width, height, true)
            val error = gl.glGetError()
            check(error == GL20.GL_NO_ERROR) { "Frame capture GL error: $error" }
            return CapturedFrame(width, height, graphics.width, graphics.height, rgba)
        } finally {
            gl.glPixelStorei(GL20.GL_PACK_ALIGNMENT, alignment.get(0))
        }
    }
}
