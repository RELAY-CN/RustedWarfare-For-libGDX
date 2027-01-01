package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.api.annotation.AsmDelete
import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.Overwrite
import org.lwjgl.opengl.GL

/** 让 Slick 在重建窗口后读取当前 GL 上下文的能力表。 */
@AsmMixin("org/newdawn/slick/opengl/pbuffer/GraphicsFactory")
object GraphicsFactoryMixin {
    /** 标记需要删除的旧静态缓存字段，避免继续持有上一窗口的函数地址。 */
    @JvmField @field:AsmDelete var cachedGLContextContextCapabilities: Any? = null

    /** GraphicsFactory 跨窗口存活，函数地址必须来自当前上下文；旧返回描述符随后由 LegacyBindings 重映射。 */
    @JvmStatic
    @Overwrite("getGLContextCapabilitiesCached()Lorg/lwjgl/opengl/ContextCapabilities;")
    fun currentCapabilities(): Any = GL.getCapabilities()
}
