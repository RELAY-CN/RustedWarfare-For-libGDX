package kim.der.relaycn.rwforlwjglc.runtime

import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.At
import kim.der.relaycn.asm.api.annotation.InjectionPoint
import kim.der.relaycn.asm.api.annotation.Redirect
import org.newdawn.slick.opengl.TextureImpl

/** NEW 重定向保留运行期调用，因此 handler 随适配层一起打入游戏运行包。 */
@AsmMixin("org/newdawn/slick/opengl/InternalTextureLoader")
object GeneratedTextureFactory {
    /** 沿用 Slick 分配的纹理名称和目标，创建能持有离屏上下文的 [GeneratedTexture]。 */
    @JvmStatic
    @Redirect(
        method = "getTexture(Lorg/newdawn/slick/opengl/ImageData;I)Lorg/newdawn/slick/opengl/Texture;",
        at = At(InjectionPoint.NEW, target = "org/newdawn/slick/opengl/TextureImpl"),
        require = 1, allow = 1,
    )
    fun create(ref: String, target: Int, id: Int): TextureImpl = GeneratedTexture(ref, target, id)
}
