package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Opcodes.POP
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.MethodInsnNode

object DesktopFrameBindings {
    private const val CONTAINER = "com/corrodinggames/rts/java/b"
    private const val ROOT = "com/corrodinggames/librocket/scripts/Root"
    private const val ELEMENT = "com/Element"
    private const val ROCKET = "com/LibRocket"
    private const val FIXES = "kim/der/relaycn/rwforlwjglc/runtime/RuntimeFixes"
    private const val MENU = "kim/der/relaycn/rwforlwjglc/runtime/SettingsMenu"
    private const val DISPLAY = "kim/der/relaycn/rwforlwjglc/compat/Display"

    fun apply(type: String, bytes: ByteArray): ByteArray {
        if (type != CONTAINER && type != ROOT && type != ELEMENT && type != ROCKET) {
            return bytes
        }
        val node = ClassNode()
        ClassReader(bytes).accept(node, 0)
        when (type) {
            CONTAINER -> moveFrameLimit(node)
            ELEMENT -> pruneFocusSearch(node)
            ROCKET -> guardExtraRender(node)
            ROOT -> patchSettings(node)
        }
        return ClassWriter(0).also { node.accept(it) }.toByteArray()
    }

    private fun moveFrameLimit(node: ClassNode) {
        val render = node.methods.single { it.name == "updateAndRender" && it.desc == "(I)V" }
        val limit = render.instructions.filterIsInstance<MethodInsnNode>().single {
            it.owner == "org/lwjgl/opengl/Display" && it.name == "sync" && it.desc == "(I)V"
        }
        limit.owner = DISPLAY
        limit.name = "limitAfterSwap"
    }

    private fun pruneFocusSearch(node: ClassNode) {
        // Rocket 给焦点元素及其祖先设置 :focus。同级的其他分支不需要再进入 JNI 遍历。
        val focus = node.methods.single { it.name == "getTopLevelFocusedElement" && it.desc == "()Lcom/Element;" }
        val child = focus.instructions.filterIsInstance<MethodInsnNode>().single {
            it.owner == ELEMENT && it.name == focus.name && it.desc == focus.desc
        }
        focus.instructions.set(
            child,
            MethodInsnNode(
                INVOKESTATIC,
                FIXES,
                "focusedChild",
                "(Lcom/Element;)Lcom/Element;",
                false,
            ),
        )
    }

    private fun guardExtraRender(node: ClassNode) {
        val update = node.methods.single { it.name == "postUpdate" && it.desc == "()V" }
        val render = update.instructions.filterIsInstance<MethodInsnNode>().single {
            it.owner == ROCKET && it.name == "render" && it.desc == "()V"
        }
        update.instructions.set(
            render,
            MethodInsnNode(INVOKESTATIC, FIXES, "renderVisibleUi", "(Lcom/LibRocket;)V", false),
        )
    }

    private fun patchSettings(node: ClassNode) {
        val open = node.methods.single { it.name == "open" && it.desc == "(Ljava/lang/String;Ljava/lang/Object;)V" }
        val document = open.instructions.filterIsInstance<MethodInsnNode>().single {
            it.owner == "com/corrodinggames/librocket/b" && it.name == "setDocument" &&
                it.desc == "(Ljava/lang/String;Ljava/util/HashMap;)Lcom/ElementDocument;"
        }
        val discard = document.next
        check(discard.opcode == POP) { "Root.open uses the return value of setDocument" }
        open.instructions.remove(discard)
        open.instructions.set(
            document,
            MethodInsnNode(
                INVOKESTATIC,
                MENU,
                "open",
                "(Lcom/LibRocket;Ljava/lang/String;Ljava/util/HashMap;)V",
                false,
            ),
        )
        val settings = node.methods.single { it.name == "loadSettings" && it.desc == "()V" }
        val checked = settings.instructions.filterIsInstance<MethodInsnNode>().filter {
            it.owner == ELEMENT && it.name == "setAttribute" &&
                it.desc == "(Ljava/lang/String;Ljava/lang/String;)V" &&
                (it.previous.previous as? LdcInsnNode)?.cst == "checked"
        }
        check(checked.size == 2) { "Expected both checkbox branches in Root.loadSettings" }
        for (write in checked) {
            settings.instructions.set(
                write,
                MethodInsnNode(INVOKESTATIC, MENU, "setChecked", "(Lcom/Element;" + write.desc.substring(1), false),
            )
        }
    }
}
