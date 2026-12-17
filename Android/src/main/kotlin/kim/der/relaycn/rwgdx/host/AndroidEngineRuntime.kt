package kim.der.relaycn.rwgdx.host

import android.content.Context
import com.badlogic.gdx.Gdx
import com.corrodinggames.rts.gameFramework.k
import kim.der.relaycn.rwgdx.audio.AndroidMusicFactory
import kim.der.relaycn.rwgdx.audio.AndroidSoundFactory
import kim.der.relaycn.rwgdx.plugin.HostResources

/**
 * 原版引擎和素材缓存为进程单例；每个 Activity 只租用当前 GL/音频后端。
 *
 * @property renderer 进程内保留的渲染适配器，随 Activity 解绑和恢复图形资源。
 */
class AndroidEngineRuntime private constructor(context: Context, val renderer: AndroidEngineRenderer) {
    private val sounds = AndroidSoundFactory(context)
    private val music = AndroidMusicFactory(context)
    /** 由 libGDX 驱动帧循环的原版引擎单例。 */
    val engine: k
    private var attached = true

    init {
        try {
            // aY 单独关闭原版游戏线程。aT 会同时切换为桌面输入，导致触屏无法确认建造。
            k.aY = true
            k.be = renderer.renderer
            com.corrodinggames.rts.gameFramework.a.e.c = sounds
            com.corrodinggames.rts.gameFramework.ax.a = music
            engine = k.c(context)
        } catch (failure: Throwable) {
            try { HostResources.close({ music.close() }, { sounds.close() }, { renderer.close() }) }
            catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    private fun attach(context: Context) {
        check(!attached) { "已有 Activity 正在使用游戏引擎" }
        attached = true
        try {
            renderer.renderer.a(context)
            k.c(context)
            renderer.resume()
            sounds.attach()
            music.attach()
        } catch (failure: Throwable) {
            // acquire 尚未返回时由此处释放已挂载资源，调用方还拿不到 runtime。
            try { detach() } catch (cleanup: Throwable) {
                if (cleanup !== failure) failure.addSuppressed(cleanup)
            }
            throw failure
        }
        Gdx.app.log("RustedWarfare", "Reattached engine resources to libGDX backend")
    }

    /** 解除当前 Activity 对音频与图形后端的占用，保留进程内的引擎实例。 */
    fun detach() {
        if (!attached) return
        attached = false
        HostResources.close({ music.detach() }, { sounds.detach() }, { renderer.releaseGraphics() })
        Gdx.app.log("RustedWarfare", "Released Activity graphics and audio handles")
    }

    /** 管理同一进程内唯一的运行时及其独占使用权。 */
    companion object {
        private var retained: AndroidEngineRuntime? = null

        /**
         * 首次获取时调用 factory 创建渲染器，后续使用应用上下文重新挂载已保留的运行时。
         *
         * @throws IllegalStateException 先前的 Activity 尚未调用 detach
         */
        @Synchronized
        fun acquire(context: Context, factory: () -> AndroidEngineRenderer): AndroidEngineRuntime {
            val application = context.applicationContext
            return retained?.also { it.attach(application) }
                ?: AndroidEngineRuntime(application, factory()).also { retained = it }
        }
    }
}
