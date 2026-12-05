package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.ALOAD
import org.objectweb.asm.Opcodes.GETFIELD
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Opcodes.POP
import org.objectweb.asm.Opcodes.PUTFIELD
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.VarInsnNode

/** FBO 登记需读取私有字段与外围 this；专用重定向尚不能绑定外围实例，保留精确指令改写。 */
object OffscreenBindings {
    private const val FBO = "org/newdawn/slick/opengl/pbuffer/FBOGraphics"
    private const val RESOURCES = "kim/der/relaycn/rwforlwjglc/runtime/TextureResources"

    fun apply(type: String, bytes: ByteArray): ByteArray {
        if (type != FBO) {
            return bytes
        }
        val node = ClassNode()
        ClassReader(bytes).accept(node, 0)
        val init = node.methods.single { it.name == "init" && it.desc == "()V" }.instructions
        val assigned = init.filterIsInstance<FieldInsnNode>().single {
            it.opcode == PUTFIELD && it.owner == FBO &&
                it.name == "FBO"
        }
        // 附件检查可能抛异常，分配 FBO 后就要登记。
        init.insert(
            assigned,
            InsnList().apply {
                add(VarInsnNode(ALOAD, 0))
                add(VarInsnNode(ALOAD, 0))
                add(FieldInsnNode(GETFIELD, FBO, "FBO", "I"))
                add(MethodInsnNode(INVOKESTATIC, RESOURCES, "trackFramebuffer", "(Ljava/lang/Object;I)V", false))
            },
        )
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
