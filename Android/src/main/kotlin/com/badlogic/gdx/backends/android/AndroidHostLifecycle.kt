package com.badlogic.gdx.backends.android

import android.opengl.GLSurfaceView
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** libGDX 仅在 finish 时 destroy；系统重建也必须在旧 GL 线程完成相同清理。 */
object AndroidHostLifecycle {
    fun destroyPaused(application: AndroidApplication) {
        val graphics = application.graphics ?: return
        destroy(graphics)
    }

    /** Surface 撤除后只派发生命周期回调，不能借用 onDrawFrame 触碰旧 EGL 上下文。 */
    @JvmStatic
    fun pause(graphics: AndroidGraphics) {
        val task = synchronized(graphics.synch) {
            if (!graphics.running) graphics.hostPauseTask ?: return
            else FutureTask<Unit> {
                callbacks(graphics, false)
            }.also {
                graphics.running = false
                graphics.pause = false
                graphics.resume = false
                graphics.hostPauseTask = it
                (graphics.getView() as GLSurfaceView).queueEvent(it)
            }
        }
        await(task, "pause")
    }

    /** AndroidGraphics.destroy 的构建期重定向同时覆盖 onPause 中的 finish。 */
    @JvmStatic
    fun destroy(graphics: AndroidGraphics) {
        val cleanup = synchronized(graphics.synch) {
            graphics.hostDisposalTask ?: FutureTask<Unit> { disposeOnGlThread(graphics) }.also {
                graphics.hostDisposalTask = it
                // 暂停后的 GL 线程仍消费事件，无需等待已撤除 Surface 的下一帧。
                (graphics.getView() as GLSurfaceView).queueEvent(it)
            }
        }
        await(cleanup, "disposal")
    }

    private fun await(task: FutureTask<*>, operation: String) {
        try { task.get(LIFECYCLE_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        catch (failure: ExecutionException) { throw failure.cause ?: failure }
        catch (failure: TimeoutException) {
            task.cancel(false)
            throw IllegalStateException("Android GL thread did not complete $operation", failure)
        } catch (failure: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Interrupted during Android backend $operation", failure)
        }
    }

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun disposeOnGlThread(graphics: AndroidGraphics) {
        synchronized(graphics.synch) {
            graphics.running = false
            graphics.pause = false
            graphics.resume = false
            graphics.destroy = false
            (graphics.synch as java.lang.Object).notifyAll()
        }
        callbacks(graphics, true)
    }

    private fun callbacks(graphics: AndroidGraphics, disposing: Boolean) {
        var failure: Throwable? = null
        fun release(action: () -> Unit) {
            try { action() } catch (next: Throwable) {
                if (failure == null) failure = next
                else if (failure !== next) failure.addSuppressed(next)
            }
        }
        if (disposing) release { graphics.clearManagedCaches() }
        val application = graphics.app
        val listeners = application.lifecycleListeners
        synchronized(listeners) {
            val snapshot = listeners.begin()
            try {
                for (index in 0 until listeners.size) release {
                    if (disposing) snapshot[index].dispose() else snapshot[index].pause()
                }
            } finally { listeners.end() }
        }
        // 后端音频在 initialize 时就已分配，应用资源则仅在 create 成功后存在。
        if (graphics.created) release {
            if (disposing) application.applicationListener.dispose() else application.applicationListener.pause()
        }
        failure?.let { throw it }
    }

    private const val LIFECYCLE_TIMEOUT_SECONDS = 4L
}
