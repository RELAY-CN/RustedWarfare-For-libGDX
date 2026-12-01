package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.ACONST_NULL
import org.objectweb.asm.Opcodes.ALOAD
import org.objectweb.asm.Opcodes.ARETURN
import org.objectweb.asm.Opcodes.GETFIELD
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Opcodes.NEW
import org.objectweb.asm.Opcodes.POP
import org.objectweb.asm.Opcodes.PUTFIELD
import org.objectweb.asm.Opcodes.PUTSTATIC
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.TypeInsnNode
import org.objectweb.asm.tree.VarInsnNode

/** 修补 Slick 的离屏纹理、帧缓冲和上下文缓存。 */
object OffscreenBindings {
    private const val LOADER = "org/newdawn/slick/opengl/InternalTextureLoader"
    private const val TEXTURE = "org/newdawn/slick/opengl/TextureImpl"
    private const val GENERATED = "kim/der/relaycn/rwforlwjglc/runtime/GeneratedTexture"
    private const val FBO = "org/newdawn/slick/opengl/pbuffer/FBOGraphics"
    private const val FACTORY = "org/newdawn/slick/opengl/pbuffer/GraphicsFactory"
    private const val RESOURCES = "kim/der/relaycn/rwforlwjglc/runtime/TextureResources"
    private const val SLICK_CALLABLE = "org/newdawn/slick/opengl/SlickCallable"

    fun apply(type: String, bytes: ByteArray): ByteArray {
        if (type != LOADER && type != FBO && type != SLICK_CALLABLE && type != FACTORY) {
            return bytes
        }
        val node = ClassNode()
        ClassReader(bytes).accept(node, 0)
        if (type == FACTORY) {
            useCurrentCapabilities(node)
        } else if (type == LOADER) {
            val method = node.methods.single {
                it.name == "getTexture" &&
                    it.desc.startsWith("(Lorg/newdawn/slick/opengl/ImageData;I)")
            }
            method.instructions.filterIsInstance<TypeInsnNode>().single {
                it.opcode == NEW && it.desc == TEXTURE
            }.desc =
                GENERATED
            method.instructions.filterIsInstance<MethodInsnNode>().single {
                it.owner == TEXTURE && it.name == "<init>"
            }.owner =
                GENERATED
        } else if (type == SLICK_CALLABLE) {
            // 恢复绑定后清空 lastUsed，否则上一张离屏纹理及其上下文会一直存活。
            val leave = node.methods.single { it.name == "leaveSafeBlock" && it.desc == "()V" }.instructions
            val restored = leave.filterIsInstance<FieldInsnNode>().single {
                it.opcode == PUTSTATIC &&
                    it.name == "inSafe"
            }
            leave.insert(
                restored,
                InsnList().apply {
                    add(InsnNode(ACONST_NULL))
                    add(FieldInsnNode(PUTSTATIC, SLICK_CALLABLE, "lastUsed", "Lorg/newdawn/slick/opengl/Texture;"))
                },
            )
        } else {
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
        }
        return ClassWriter(ClassWriter.COMPUTE_MAXS).also { node.accept(it) }.toByteArray()
    }

    private fun useCurrentCapabilities(factory: ClassNode) {
        // GraphicsFactory 跨窗口存活，LWJGL 3 的扩展和函数地址属于当前 GL 上下文。
        val descriptor = "Lorg/lwjgl/opengl/ContextCapabilities;"
        val getter = factory.methods.single {
            it.name == "getGLContextCapabilitiesCached" && it.desc == "()$descriptor"
        }
        val query = getter.instructions.filterIsInstance<MethodInsnNode>().single {
            it.opcode == INVOKESTATIC && it.owner == "org/lwjgl/opengl/GLContext" &&
                it.name == "getCapabilities" && it.desc == getter.desc
        }
        getter.instructions.clear()
        getter.localVariables?.clear()
        getter.instructions.add(query.clone(null))
        getter.instructions.add(InsnNode(ARETURN))
        factory.fields.remove(
            factory.fields.single {
                it.name == "cachedGLContextContextCapabilities" &&
                    it.desc == descriptor
            },
        )
    }
}
