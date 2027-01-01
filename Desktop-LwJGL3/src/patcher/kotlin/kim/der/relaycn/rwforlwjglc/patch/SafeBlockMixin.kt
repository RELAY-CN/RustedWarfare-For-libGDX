package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.api.annotation.AsmInject
import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.InjectionPoint
import kim.der.relaycn.asm.api.annotation.Shadow
import org.newdawn.slick.opengl.Texture

/** 固定 Slick 1.15 的第二个 RETURN 位于恢复绑定和 inSafe=false 之后；第一个是早退。 */
@AsmMixin("org/newdawn/slick/opengl/SlickCallable")
object SafeBlockMixin {
    /** 映射 Slick 保存的上一次纹理绑定，供退出保护区时清理。 */
    @JvmField @Shadow var lastUsed: Texture? = null

    /** 仅在恢复绑定完成后释放静态引用，保留早退分支的原始状态。 */
    @JvmStatic
    @AsmInject(method = "leaveSafeBlock()V", target = InjectionPoint.RETURN,
        inline = true, ordinal = 1, require = 1, allow = 1)
    fun clearRestoredTexture() { lastUsed = null }
}
