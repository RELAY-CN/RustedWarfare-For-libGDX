package kim.der.relaycn.rwgdx.audio

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Music
import com.corrodinggames.rts.gameFramework.am
import com.corrodinggames.rts.gameFramework.aq
import com.corrodinggames.rts.gameFramework.ar
import com.corrodinggames.rts.gameFramework.`as` as MusicPlayer

/** 通过游戏文件接口加载桌面音乐，工厂统一管理曲目的资源寿命。 */
class DesktopMusicFactory : aq(), AutoCloseable {
    private val tracks = mutableListOf<Music>()
    /** 关联引擎管理器，供原版音乐协议使用。 */
    override fun a(manager: am) { e = manager }
    /** 返回 false，使音乐更新留在 libGDX 渲染线程。 */
    // OpenALMusic 的更新与曲目集合由 libGDX 渲染线程管理。
    override fun d() = false
    /**
     * 读取并关闭游戏音乐流，为每次加载创建独立曲目。
     *
     * @throws IllegalArgumentException 引擎找不到指定资源
     */
    override fun a(name: String): ar {
        val stream = requireNotNull(com.corrodinggames.rts.gameFramework.e.a.k(name)) { "音乐资源不存在: $name" }
        val music = Gdx.audio.newMusic(StreamAudioFile(name, stream.use { it.readBytes() }))
        tracks.add(music)
        return Track(name, this, music)
    }
    /** 创建保留当前选曲的播放器，首次播放前须选择本实现提供的曲目。 */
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
    /** 响应引擎的关闭请求并释放所有曲目。 */
    override fun b() = close()
    /** 释放所有已加载的音乐对象并清空曲目列表。 */
    override fun close() { tracks.forEach { it.dispose() }; tracks.clear() }
    private class Track(name: String, factory: aq, val music: Music) : ar(name, factory)
}
