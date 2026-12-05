package kim.der.relaycn.rwgdx.audio

import android.content.Context
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.files.FileHandle
import java.io.File
import java.io.InputStream

/** 音频流随进程引擎保留，使用私有文件避免后台清理 cacheDir 后无法重挂。 */
internal class AndroidAudioFiles(private val context: Context) : AutoCloseable {
    private val files = mutableListOf<File>()

    fun copy(stream: InputStream): FileHandle {
        val file = File.createTempFile("rw-gdx-audio-", ".audio", directory(context))
        files.add(file)
        stream.use { input -> file.outputStream().use { input.copyTo(it) } }
        return Gdx.files.absolute(file.absolutePath)
    }

    override fun close() {
        files.forEach { file -> check(!file.exists() || file.delete()) { "无法删除音频缓存: $file" } }
        files.clear()
    }

    private companion object {
        private var retainedDirectory: File? = null

        @Synchronized
        fun directory(context: Context): File = retainedDirectory ?: File(context.filesDir, "libgdx-audio").also {
            // 同一进程的两个工厂共用目录；新进程首次打开时回收上次异常退出的文件。
            check(!it.exists() || it.deleteRecursively()) { "无法回收旧音频文件: $it" }
            check(it.mkdirs()) { "无法创建音频目录: $it" }
            retainedDirectory = it
        }
    }
}
