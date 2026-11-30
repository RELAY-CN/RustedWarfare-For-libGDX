package kim.der.relaycn.rwgdx

import com.LibRocket
import com.badlogic.gdx.backends.lwjgl.desktopGl
import kim.der.relaycn.rwframework.desktop.DesktopBackend
import org.newdawn.slick.opengl.InternalTextureLoader
import org.newdawn.slick.opengl.TextureImpl
import java.io.Closeable
import java.io.IOException
import java.util.Collections
import java.util.WeakHashMap

class DesktopRenderer : GdxRenderBackend(desktopGl()), DesktopBackend {
    private val textures = Collections.synchronizedMap(WeakHashMap<Any, Int>())
    override fun initialize() {
        println("[libGDX] desktop renderer active")
    }

    override fun prepareChatFont(rocket: Any) {
        val document = (rocket as LibRocket).activeDocument ?: return
        if (document.documentPath == "battleroom.rml") {
            document.findByClassName("textinputUnicodeWrap")?.compareAndAddClass("unicodeWasTyped")
        }
    }

    // 原版宿主处理桌面输入法。此后端没有额外候选窗需要同步。
    override fun updateIme(rocket: Any) = Unit

    override fun closeAudioStreams(stream: Any) {
        var failure: IOException? = null
        for (name in listOf("bufferOutputStream", "bufferInputStream", "source")) {
            val field = stream.javaClass.getDeclaredField(name).apply { isAccessible = true }
            try {
                (field.get(stream) as Closeable?)?.close()
            } catch (e: IOException) {
                if (failure == null) failure = e else failure.addSuppressed(e)
            }
        }
        failure?.let { throw it }
    }

    override fun trackTexture(texture: Any) {
        textures[texture] = (texture as TextureImpl).textureID
    }

    override fun releaseTexture(texture: Any, cacheName: String?) {
        val id = textures.remove(texture) ?: return
        if (id != 0) gl.glDeleteTexture(id)
        if (TextureImpl.getLastBind() === texture) TextureImpl.bindNone()
        cacheName?.let { InternalTextureLoader.get().clear(it) }
    }
}
