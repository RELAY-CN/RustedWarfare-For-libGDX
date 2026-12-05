package kim.der.relaycn.rwgdx.audio

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Music
import com.corrodinggames.rts.gameFramework.am
import com.corrodinggames.rts.gameFramework.aq
import com.corrodinggames.rts.gameFramework.ar
import com.corrodinggames.rts.gameFramework.`as` as MusicPlayer

class DesktopMusicFactory : aq(), AutoCloseable {
    private val tracks = mutableListOf<Music>()
    override fun a(manager: am) { e = manager }
    // OpenALMusic 的更新与曲目集合由 libGDX 渲染线程管理。
    override fun d() = false
    override fun a(name: String): ar {
        val stream = requireNotNull(com.corrodinggames.rts.gameFramework.e.a.k(name)) { "音乐资源不存在: $name" }
        val music = Gdx.audio.newMusic(StreamAudioFile(name, stream.use { it.readBytes() }))
        tracks.add(music)
        return Track(name, this, music)
    }
    override fun a(): MusicPlayer = object : MusicPlayer() {
        private var selected: Music? = null
        override fun a(track: ar) { selected = (track as Track).music }
        override fun a(volume: Float) { selected?.volume = volume.coerceIn(0f, 1f) }
        override fun a(loop: Boolean) { checkNotNull(selected).apply { isLooping = loop; play() } }
        override fun a() { selected?.pause() }
        override fun b() { selected?.play() }
        override fun c() = selected?.isPlaying == true
        override fun d() { selected?.stop() }
        override fun e() { selected?.stop(); selected = null }
    }
    override fun b() = close()
    override fun close() { tracks.forEach { it.dispose() }; tracks.clear() }
    private class Track(name: String, factory: aq, val music: Music) : ar(name, factory)
}
