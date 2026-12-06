package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.ACONST_NULL
import org.objectweb.asm.Opcodes.ALOAD
import org.objectweb.asm.Opcodes.GETFIELD
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Opcodes.POP
import org.objectweb.asm.Opcodes.PUTFIELD
import org.objectweb.asm.Opcodes.PUTSTATIC
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.VarInsnNode

/** 精确改写尚不能由固定框架版本表达的纹理恢复与 FBO 生命周期。 */
object OffscreenBindings {
    private const val FBO = "org/newdawn/slick/opengl/pbuffer/FBOGraphics"
    private const val SLICK_CALLABLE = "org/newdawn/slick/opengl/SlickCallable"
    private const val RESOURCES = "kim/der/relaycn/rwforlwjglc/runtime/TextureResources"

    fun apply(type: String, bytes: ByteArray): ByteArray {
        if (type != FBO && type != SLICK_CALLABLE) {
            return bytes
        }
        val node = ClassNode()
        ClassReader(bytes).accept(node, 0)
        if (type == SLICK_CALLABLE) {
            val leave = node.methods.single { it.name == "leaveSafeBlock" && it.desc == "()V" }.instructions
            val restored = leave.filterIsInstance<FieldInsnNode>().single {
                it.opcode == PUTSTATIC && it.owner == SLICK_CALLABLE && it.name == "inSafe" && it.desc == "Z"
            }
            // 固定框架的 inline RETURN 不支持 ordinal；绑定恢复后的唯一写点不会影响早退。
            leave.insert(restored, InsnList().apply {
                add(InsnNode(ACONST_NULL))
                add(FieldInsnNode(PUTSTATIC, SLICK_CALLABLE, "lastUsed", "Lorg/newdawn/slick/opengl/Texture;"))
            })
            return ClassWriter(ClassWriter.COMPUTE_MAXS).also { node.accept(it) }.toByteArray()
        }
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
