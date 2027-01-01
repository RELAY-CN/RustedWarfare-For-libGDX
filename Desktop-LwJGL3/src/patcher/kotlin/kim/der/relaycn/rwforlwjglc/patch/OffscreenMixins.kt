package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.data.AsmInfo
import kim.der.relaycn.asm.data.MixinAnnotations
import kim.der.relaycn.asm.data.MixinClass
import kim.der.relaycn.asm.transformer.AsmTransformer
import kim.der.relaycn.asm.transformer.TargetClassContext
import kim.der.relaycn.asm.utils.transformer.ClassFileSource
import kim.der.relaycn.asm.utils.transformer.ClassHierarchy
import kim.der.relaycn.rwforlwjglc.runtime.GeneratedTextureFactory
import kim.der.relaycn.rwforlwjglc.runtime.TextureResources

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
