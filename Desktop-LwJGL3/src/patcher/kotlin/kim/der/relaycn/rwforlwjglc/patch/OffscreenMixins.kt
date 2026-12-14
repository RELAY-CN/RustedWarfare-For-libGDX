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
import kim.der.relaycn.rwforlwjglc.runtime.GeneratedTextureFactory
import kim.der.relaycn.rwforlwjglc.runtime.TextureResources
import org.lwjgl.opengl.GL
import org.newdawn.slick.opengl.Texture

/** 局部应用桌面资源补丁，不向共享 AsmRegistry 注册后端专用行为。 */
object OffscreenMixins : AsmTransformer() {
    /** 按目标类内部名索引声明元数据，组包时不触发 GL 相关对象初始化。 */
    private val mixins = listOf(
        GeneratedTextureFactory::class.java, TextureResources::class.java,
        GraphicsFactoryMixin::class.java, TextureFinalizerMixin::class.java, SafeBlockMixin::class.java,
    ).map(MixinClass::read)
        .associateBy { requireNotNull(it.getAnnotation(MixinAnnotations.ASM_MIXIN)).value }

    /**
     * 用运行包的类层次应用当前后端的资源补丁。
     *
     * @param className 待匹配的 JVM 内部类名。
     * @param classfileBuffer 前一阶段输出的类字节码。
     * @param source 解析父类与接口时使用的类文件来源。
     * @return 匹配目标的改写结果，未匹配时返回原数组。
     * @throws IllegalStateException 命中声明却未实际应用补丁。
     */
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

/** 移除原版纹理的终结器，避免与渲染线程的资源回收重复。 */
@AsmMixin("com/corrodinggames/rts/java/s")
object TextureFinalizerMixin {
    /** GL 资源由渲染线程回收，禁止原版 Finalizer 线程再次释放。 */
    @JvmStatic @AsmDelete("finalize()V")
    fun removeFinalizer() = Unit
}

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
