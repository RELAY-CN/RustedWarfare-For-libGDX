package kim.der.relaycn.rwgdx.audio

import android.content.Context
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Music
import com.badlogic.gdx.files.FileHandle
import com.corrodinggames.rts.gameFramework.ax
import com.corrodinggames.rts.gameFramework.bf
import com.corrodinggames.rts.gameFramework.bg
import com.corrodinggames.rts.gameFramework.bh
import com.corrodinggames.rts.gameFramework.e.a as GameFiles

/** 按名称缓存曲目文件，管理可随 Activity 音频后端重新挂载的播放器。 */
class AndroidMusicFactory(context: Context) : bf(), AutoCloseable {
    private val files = AndroidAudioFiles(context)
    private val tracks = mutableMapOf<String, FileHandle>()
    private val players = mutableListOf<Player>()
    private var closed = false
    private var attached = true

    /** 保存原版音乐管理器的引用。 */
    override fun a(manager: ax) { e = manager }
    /**
     * 首次按名称复制音乐资源，后续曲目复用同一文件。
     *
     * @throws IllegalStateException 工厂已关闭
     * @throws IllegalArgumentException 引擎无法打开资源
     */
    override fun a(name: String): bg = synchronized(this) {
        check(!closed) { "音乐工厂已关闭" }
        val file = tracks.getOrPut(name) {
            files.copy(requireNotNull(GameFiles.k(name)) { "音乐资源不存在: $name" })
        }
        Track(name, file)
    }

    /** 创建由工厂跟踪的播放器，实际音频句柄在播放时创建。 */
    override fun a(): bh = synchronized(this) {
        check(!closed) { "音乐工厂已关闭" }
        Player().also { players.add(it) }
    }

    private class Track(name: String, val file: FileHandle) : bg(name)

    private inner class Player : bh() {
        private var selected: Track? = null
        private var music: Music? = null
        private var volume = 0f
        private var loop = false
        private var playRequested = false

        override fun a(track: bg) = synchronized(this@AndroidMusicFactory) { selected = track as Track }
        override fun a(value: Float) = synchronized(this@AndroidMusicFactory) {
            volume = value.coerceIn(0f, 1f)
            music?.volume = volume
        }
        override fun a(loop: Boolean) = synchronized(this@AndroidMusicFactory) {
            this.loop = loop
            playRequested = true
            if (!closed && attached) {
                music?.dispose()
                music = null
                music = Gdx.audio.newMusic(checkNotNull(selected).file)
                music!!.apply {
                    isLooping = loop
                    volume = this@Player.volume
                    setOnCompletionListener { completed ->
                        synchronized(this@AndroidMusicFactory) {
                            if (music === completed) playRequested = false
                        }
                    }
                    play()
                }
            }
        }
        override fun a() = synchronized(this@AndroidMusicFactory) { playRequested = false; music?.pause(); Unit }
        override fun b() = synchronized(this@AndroidMusicFactory) {
            playRequested = true
            if (!closed && attached) {
                if (music == null && selected != null) a(loop) else music?.play()
            }
            Unit
        }
        override fun c() = synchronized(this@AndroidMusicFactory) { music?.isPlaying == true }
        override fun d() = synchronized(this@AndroidMusicFactory) { playRequested = false; music?.stop(); Unit }
        override fun e() = synchronized(this@AndroidMusicFactory) {
            playRequested = false
            music?.dispose()
            music = null
            selected = null
        }
        // Android backend 先释放播放器再通知应用，必须保留引擎意图而非读取失效句柄。
        fun detach() { music?.dispose(); music = null }
        fun attach() { if (playRequested && selected != null) a(loop) }
    }

    /** 重新挂载音频后端，为仍请求播放且已有选曲的播放器重新开始播放。 */
    fun attach() = synchronized(this) {
        check(!closed); attached = true
        players.forEach { it.attach() }
    }
    /** 释放音乐句柄，保留选曲、音量、循环设置和播放请求。 */
    fun detach() = synchronized(this) {
        attached = false
        players.forEach { it.detach() }
    }

    /** 永久关闭工厂，清除所有播放器的选曲和播放请求，并清理曲目文件。 */
    override fun close() = synchronized(this) {
        // 引擎音乐线程和 Activity 销毁共享此锁，禁止释放后继续播放。
        closed = true
        players.forEach { it.e() }
        players.clear()
        tracks.clear()
        files.close()
    }
}
