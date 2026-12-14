package kim.der.relaycn.rwgdx.audio

import android.content.Context
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Sound
import com.badlogic.gdx.files.FileHandle
import com.corrodinggames.rts.gameFramework.a.h
import com.corrodinggames.rts.gameFramework.a.i
import com.corrodinggames.rts.gameFramework.utility.o

/** 通过应用私有文件保留音效源，支持 Activity 更换音频后端后重新加载。 */
class AndroidSoundFactory(private val context: Context) : h(), AutoCloseable {
    private val files = AndroidAudioFiles(context)
    private val sounds = mutableListOf<LoadedSound>()
    private var closed = false
    private var attached = true

    /** 始终使用构造时提供的上下文，忽略引擎后续传入的上下文。 */
    override fun a(context: Context) = Unit
    /** 复制原始资源并按资源条目名称注册音效，工厂关闭后拒绝加载。 */
    override fun a(id: Int): i = synchronized(this) {
        check(!closed) { "音效工厂已关闭" }
        load(context.resources.getResourceEntryName(id), files.copy(context.resources.openRawResource(id)), this)
    }

    /** 将音频流复制到私有文件并关闭流，创建不写入引擎名称表的音效。 */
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

    /** 允许再次播放，已释放的音效句柄在下次播放时按需重建。 */
    fun attach() = synchronized(this) { check(!closed); attached = true }
    /** 禁止播放并释放当前音效句柄，保留源文件供下次挂载。 */
    fun detach() = synchronized(this) {
        attached = false
        sounds.forEach { it.release() }
    }

    /** 永久停止播放，释放音效句柄并清理工厂创建的音频文件。 */
    override fun close() = synchronized(this) {
        closed = true
        detach()
        sounds.clear()
        files.close()
    }
}
