package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.api.annotation.AsmDelete
import kim.der.relaycn.asm.api.annotation.AsmInject
import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.InjectionPoint
import kim.der.relaycn.asm.api.annotation.Overwrite
import kim.der.relaycn.asm.api.annotation.Shadow
import kim.der.relaycn.asm.data.AsmInfo
import kim.der.relaycn.asm.data.MixinAnnotations
import kim.der.relaycn.asm.data.MixinClass
import kim.der.relaycn.asm.transformer.AsmTransformer
import kim.der.relaycn.asm.transformer.TargetClassContext
import kim.der.relaycn.asm.utils.transformer.ClassFileSource
import kim.der.relaycn.asm.utils.transformer.ClassHierarchy
import org.lwjgl.opengl.GL
import org.newdawn.slick.opengl.Texture

/** 局部应用桌面资源补丁，不向共享 AsmRegistry 注册后端专用行为。 */
object OffscreenMixins : AsmTransformer() {
    private val mixinSource = ClassFileSource.fromLoader(OffscreenMixins::class.java.classLoader)
    private val mixins = listOf(
        "runtime/GeneratedTextureFactory", "runtime/TextureResources",
        "patch/GraphicsFactoryMixin", "patch/TextureFinalizerMixin", "patch/SafeBlockMixin",
    ).map { name ->
        val internalName = "kim/der/relaycn/rwforlwjglc/$name"
        MixinClass.read(requireNotNull(mixinSource.read(internalName)) { "Missing Mixin: $internalName" }, mixinSource)
    }.associateBy { requireNotNull(it.getAnnotation(MixinAnnotations.ASM_MIXIN)).value }

    override fun transform(className: String, classfileBuffer: ByteArray, source: ClassFileSource): ByteArray {
        val mixin = mixins[className] ?: return classfileBuffer
        val (node, reader) = readClassWithReader(className, classfileBuffer)
        val hierarchy = ClassHierarchy(source, node)
        check(TargetClassContext(className, node, AsmInfo(mixin, listOf(className)), hierarchy).applyAsm()) {
            "Offscreen mixin ${mixin.simpleName} did not transform $className"
        }
        return writeClass(node, hierarchy, reader)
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

/** 固定 Slick 1.15 的第二个 RETURN 位于恢复绑定和 inSafe=false 之后；第一个是早退。 */
@AsmMixin("org/newdawn/slick/opengl/SlickCallable")
object SafeBlockMixin {
    @JvmField @Shadow var lastUsed: Texture? = null

    @JvmStatic
    @AsmInject(method = "leaveSafeBlock()V", target = InjectionPoint.RETURN,
        inline = true, ordinal = 1, require = 1, allow = 1)
    fun clearRestoredTexture() { lastUsed = null }
}
