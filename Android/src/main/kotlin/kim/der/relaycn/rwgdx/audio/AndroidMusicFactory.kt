package kim.der.relaycn.rwgdx.audio

import android.content.Context
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Music
import com.badlogic.gdx.files.FileHandle
import com.corrodinggames.rts.zx.gameFramework.ax
import com.corrodinggames.rts.zx.gameFramework.bf
import com.corrodinggames.rts.zx.gameFramework.bg
import com.corrodinggames.rts.zx.gameFramework.bh
import com.corrodinggames.rts.zx.gameFramework.e.a as GameFiles

class AndroidMusicFactory(context: Context) : bf(), AutoCloseable {
    private val files = AndroidAudioFiles(context)
    private val tracks = mutableMapOf<String, FileHandle>()
    private val players = mutableListOf<Player>()
    private var closed = false
    private var attached = true

    override fun a(manager: ax) { e = manager }
    override fun a(name: String): bg = synchronized(this) {
        check(!closed) { "音乐工厂已关闭" }
        val file = tracks.getOrPut(name) {
            files.copy(requireNotNull(GameFiles.k(name)) { "音乐资源不存在: $name" })
        }
        Track(name, file)
    }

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

    fun attach() = synchronized(this) {
        check(!closed); attached = true
        players.forEach { it.attach() }
    }
    fun detach() = synchronized(this) {
        attached = false
        players.forEach { it.detach() }
    }

    override fun close() = synchronized(this) {
        // 引擎音乐线程和 Activity 销毁共享此锁，禁止释放后继续播放。
        closed = true
        players.forEach { it.e() }
        players.clear()
        tracks.clear()
        files.close()
    }
}
