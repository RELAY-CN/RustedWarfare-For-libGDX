package kim.der.relaycn.rwforlwjglc.runtime

import org.newdawn.slick.Graphics
import org.newdawn.slick.opengl.TextureImpl

/** 离屏上下文由生成的纹理持有。子图共享同一上下文，丢弃整张图后环引用可以被 GC。 */
class GeneratedTexture(ref: String, target: Int, id: Int) : TextureImpl(ref, target, id) {
    var graphics: Graphics? = null
}
