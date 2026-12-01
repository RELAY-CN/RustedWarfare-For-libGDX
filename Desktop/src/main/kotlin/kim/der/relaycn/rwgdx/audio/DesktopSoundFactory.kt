package kim.der.relaycn.rwgdx.audio

import android.content.Context
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Sound
import com.badlogic.gdx.files.FileHandle
import com.corrodinggames.rts.gameFramework.a.h
import com.corrodinggames.rts.gameFramework.a.i
import com.corrodinggames.rts.gameFramework.f as EngineMath
import com.corrodinggames.rts.gameFramework.utility.j

class DesktopSoundFactory : h(), AutoCloseable {
    private val sounds = mutableListOf<Sound>()
    override fun a(context: Context) = Unit
    override fun a(id: Int): i {
        val path = requireNotNull(EngineMath.f(id)) { "未知声音资源: $id" }
        return load(path, Gdx.files.internal(path), true)
    }
    override fun a(name: String, stream: j, register: Boolean): i =
        load(name, StreamAudioFile(stream.d(), stream.use { it.readBytes() }), register)
    private fun load(name: String, file: FileHandle, register: Boolean): i {
        val sound = Gdx.audio.newSound(file); sounds.add(sound)
        return object : i(name, if (register) this else null) {
            override fun a(left: Float, right: Float, priority: Int, loops: Int, rate: Float) {
                val volume = maxOf(left, right).coerceIn(0f, 1f)
                val pan = if (volume == 0f) 0f else ((right - left) / volume).coerceIn(-1f, 1f)
                if (loops == -1) sound.loop(volume, rate, pan) else sound.play(volume, rate, pan)
            }
            override fun a() = 0 // libGDX 不公开解码后的内存占用。
        }
    }
    override fun close() { sounds.forEach { it.dispose() }; sounds.clear() }
}
