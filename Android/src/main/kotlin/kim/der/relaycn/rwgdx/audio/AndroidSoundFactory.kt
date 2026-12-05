package kim.der.relaycn.rwgdx.audio

import android.content.Context
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Sound
import com.badlogic.gdx.files.FileHandle
import com.corrodinggames.rts.zx.gameFramework.a.h
import com.corrodinggames.rts.zx.gameFramework.a.i
import com.corrodinggames.rts.zx.gameFramework.utility.o

class AndroidSoundFactory(private val context: Context) : h(), AutoCloseable {
    private val files = AndroidAudioFiles(context)
    private val sounds = mutableListOf<LoadedSound>()
    private var closed = false
    private var attached = true

    override fun a(context: Context) = Unit
    override fun a(id: Int): i = synchronized(this) {
        check(!closed) { "音效工厂已关闭" }
        load(context.resources.getResourceEntryName(id), files.copy(context.resources.openRawResource(id)), this)
    }

    override fun a(name: String, stream: o): i = synchronized(this) {
        check(!closed) { "音效工厂已关闭" }
        load(name, files.copy(stream), null)
    }

    private fun load(name: String, file: FileHandle, registry: h?): i {
        return LoadedSound(name, file, registry).also { sounds.add(it) }
    }

    private inner class LoadedSound(name: String, private val file: FileHandle, registry: h?) : i(name, registry) {
        private var sound: Sound? = Gdx.audio.newSound(file)
        override fun a(left: Float, right: Float, rate: Float) = synchronized(this@AndroidSoundFactory) {
            if (!closed && attached) {
                val current = sound ?: Gdx.audio.newSound(file).also { sound = it }
                val volume = maxOf(left, right).coerceIn(0f, 1f)
                val pan = if (volume == 0f) 0f else ((right - left) / volume).coerceIn(-1f, 1f)
                current.play(volume, rate, pan)
            }
            Unit
        }
        fun release() { sound?.dispose(); sound = null }
    }

    fun attach() = synchronized(this) { check(!closed); attached = true }
    fun detach() = synchronized(this) {
        attached = false
        sounds.forEach { it.release() }
    }

    override fun close() = synchronized(this) {
        closed = true
        detach()
        sounds.clear()
        files.close()
    }
}
