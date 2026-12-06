package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.api.annotation.AsmDelete
import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.Overwrite
import kim.der.relaycn.asm.data.AsmInfo
import kim.der.relaycn.asm.transformer.AsmTransformer
import kim.der.relaycn.asm.transformer.TargetClassContext
import kim.der.relaycn.rwforlwjglc.runtime.GeneratedTextureFactory
import org.lwjgl.opengl.GL

/** 局部应用桌面资源补丁，不向共享 AsmRegistry 注册后端专用行为。 */
object OffscreenMixins : AsmTransformer() {
    private val mixins = listOf(
        GeneratedTextureFactory::class.java,
        GraphicsFactoryMixin::class.java,
        TextureFinalizerMixin::class.java,
    ).associateBy { it.getAnnotation(AsmMixin::class.java).value }

    override fun transform(className: String, classfileBuffer: ByteArray, loader: ClassLoader?): ByteArray {
        val mixin = mixins[className] ?: return classfileBuffer
        val (node, reader) = readClassWithReader(className, classfileBuffer)
        check(TargetClassContext(className, node, AsmInfo(mixin, listOf(className))).applyAsm()) {
            "Offscreen mixin ${mixin.simpleName} did not transform $className"
        }
        return writeClass(node, loader, reader)
    }
}

@AsmMixin("org/newdawn/slick/opengl/pbuffer/GraphicsFactory")
object GraphicsFactoryMixin {
    @JvmField @field:AsmDelete var cachedGLContextContextCapabilities: Any? = null

    /** GraphicsFactory 跨窗口存活，函数地址必须来自当前上下文；旧返回描述符随后由 LegacyBindings 重映射。 */
    @JvmStatic
    @Overwrite("getGLContextCapabilitiesCached()Lorg/lwjgl/opengl/ContextCapabilities;")
    fun currentCapabilities(): Any = GL.getCapabilities()
}

@AsmMixin("com/corrodinggames/rts/java/s")
object TextureFinalizerMixin {
    /** GL 资源由渲染线程回收，禁止原版 Finalizer 线程再次释放。 */
    @JvmStatic @AsmDelete("finalize()V")
    fun removeFinalizer() = Unit
}
