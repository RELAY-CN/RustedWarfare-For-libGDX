package kim.der.relaycn.rwforlwjglc.runtime

import org.newdawn.slick.Graphics
import org.newdawn.slick.opengl.TextureImpl

/** 离屏上下文由生成的纹理持有。子图共享同一上下文，丢弃整张图后环引用可以被 GC。 */
class GeneratedTexture(ref: String, target: Int, id: Int) : TextureImpl(ref, target, id) {
    var graphics: Graphics? = null
}

class OffscreenGraphics {
    fun get(texture: Any?): Any? = (texture as? GeneratedTexture)?.graphics

    fun put(texture: Any, graphics: Any): Any? {
        // Slick 的 FBO 和 pbuffer 构造器均先用 createTexture 替换目标纹理，再登记上下文。
        val target = texture as GeneratedTexture
        val previous = target.graphics
        target.graphics = graphics as Graphics
        return previous
    }

    fun remove(texture: Any?): Any? {
        val target = texture as? GeneratedTexture ?: return null
        return target.graphics.also { target.graphics = null }
    }
}
