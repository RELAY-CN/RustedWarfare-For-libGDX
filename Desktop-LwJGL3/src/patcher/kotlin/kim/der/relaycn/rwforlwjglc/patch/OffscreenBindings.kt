package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.ALOAD
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Opcodes.POP
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.VarInsnNode

/** 销毁替换需要把外围 this 传给静态替代方法；专用 Redirect 尚不支持此绑定。 */
object OffscreenBindings {
    /** 仅改写 Slick 的帧缓冲实现，保留其他绘图后端。 */
    private const val FBO = "org/newdawn/slick/opengl/pbuffer/FBOGraphics"
    /** 接收绘图实例并安排资源回收的运行时类。 */
    private const val RESOURCES = "kim/der/relaycn/rwforlwjglc/runtime/TextureResources"

    /**
     * 将 FBOGraphics.destroy 中唯一的帧缓冲删除调用替换为按实例回收。
     * 目标方法或删除调用缺失、重复时终止组包，以免误改其他指令。
     *
     * @param type JVM 内部类名。
     * @param bytes 当前类的字节码。
     * @return 重写后的类字节码，其他类沿用输入数组。
     */
    fun apply(type: String, bytes: ByteArray): ByteArray {
        if (type != FBO) {
            return bytes
        }
        val node = ClassNode()
        ClassReader(bytes).accept(node, 0)
        val destroy = node.methods.single { it.name == "destroy" && it.desc == "()V" }.instructions
        val deletion = destroy.filterIsInstance<MethodInsnNode>().single {
            it.name == "glDeleteFramebuffersEXT" &&
                it.desc == "(Ljava/nio/IntBuffer;)V"
        }
        destroy.insertBefore(deletion, InsnNode(POP))
        destroy.insertBefore(deletion, VarInsnNode(ALOAD, 0))
        destroy.set(deletion, MethodInsnNode(INVOKESTATIC, RESOURCES, "retire", "(Ljava/lang/Object;)V", false))
        return ClassWriter(ClassWriter.COMPUTE_MAXS).also { node.accept(it) }.toByteArray()
    }
}
