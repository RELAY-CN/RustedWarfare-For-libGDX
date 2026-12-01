package kim.der.relaycn.rwgdx.audio

import com.badlogic.gdx.files.FileHandle
import java.io.ByteArrayInputStream
import java.io.InputStream

/** 保留资源流语义，兼容 rwmod 压缩包；不借用旧 OpenAL/Slick 工厂。 */
internal class StreamAudioFile(name: String, private val bytes: ByteArray) : FileHandle(name) {
    override fun read(): InputStream = ByteArrayInputStream(bytes)
    override fun length() = bytes.size.toLong()
}
