package kim.der.relaycn.rwgdx.host

import android.content.Context
import com.badlogic.gdx.Gdx
import com.corrodinggames.rts.zx.gameFramework.k
import kim.der.relaycn.rwgdx.audio.AndroidMusicFactory
import kim.der.relaycn.rwgdx.audio.AndroidSoundFactory
import kim.der.relaycn.rwgdx.plugin.HostResources

/** 原版引擎和素材缓存为进程单例；每个 Activity 只租用当前 GL/音频后端。 */
class AndroidEngineRuntime private constructor(context: Context, val renderer: AndroidEngineRenderer) {
    private val sounds = AndroidSoundFactory(context)
    private val music = AndroidMusicFactory(context)
    val engine: k
    private var attached = true

    init {
        try {
            // 唯一帧驱动来自 libGDX，不允许原版另建游戏线程。
            k.aT = true
            k.be = renderer.renderer
            com.corrodinggames.rts.zx.gameFramework.a.e.c = sounds
            com.corrodinggames.rts.zx.gameFramework.ax.a = music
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

    fun detach() {
        if (!attached) return
        attached = false
        HostResources.close({ music.detach() }, { sounds.detach() }, { renderer.releaseGraphics() })
        Gdx.app.log("RustedWarfare", "Released Activity graphics and audio handles")
    }

    companion object {
        private var retained: AndroidEngineRuntime? = null

        @Synchronized
        fun acquire(context: Context, factory: () -> AndroidEngineRenderer): AndroidEngineRuntime {
            val application = context.applicationContext
            return retained?.also { it.attach(application) }
                ?: AndroidEngineRuntime(application, factory()).also { retained = it }
        }
    }
}
