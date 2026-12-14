package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.VarInsnNode
import org.objectweb.asm.util.CheckClassAdapter
import java.io.PrintWriter
import java.io.StringWriter
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.jar.JarFile

/** 用游戏运行包自己的类加载器校验补丁。 */
object BytecodeAudit {
    /**
     * 按运行包内的补丁清单校验字节码、成员签名和 Slick 资源回收的指令顺序。
     * 只加载类以解析引用，不启动游戏或初始化窗口。
     *
     * @param args 唯一参数为包含 META-INF/rw-patches.txt 的运行包路径。
     * @throws IllegalStateException ASM 报告诊断信息或关键指令布局不符合预期。
     */
    @JvmStatic
    fun main(args: Array<String>) {
        val path = Path.of(args.single())
        JarFile(path.toFile()).use { jar ->
            URLClassLoader(arrayOf(path.toUri().toURL()), ClassLoader.getPlatformClassLoader()).use { loader ->
                val patched = jar.getInputStream(jar.getJarEntry("META-INF/rw-patches.txt"))
                    .bufferedReader().useLines { lines ->
                        lines.filter { it.startsWith("PATCH ") }.map { it.removePrefix("PATCH ") }.toList()
                    }
                for (name in patched) {
                    val diagnostics = StringWriter()
                    jar.getInputStream(jar.getJarEntry(name)).use { input ->
                        val reader = ClassReader(input)
                        CheckClassAdapter.verify(reader, loader, false, PrintWriter(diagnostics))
                        if (reader.className == "org/newdawn/slick/opengl/SlickCallable") {
                            verifySafeBlockCleanup(reader)
                        }
                        if (reader.className == "org/newdawn/slick/opengl/pbuffer/FBOGraphics") {
                            verifyFramebufferRegistration(reader)
                        }
                    }
                    check(diagnostics.toString().isBlank()) { "$name\n$diagnostics" }
                    // 解析成员签名时也会加载其中引用的类。此处只校验，不初始化游戏。
                    val type = Class.forName(name.removeSuffix(".class").replace('/', '.'), false, loader)
                    type.declaredMethods
                    type.declaredConstructors
                    type.declaredFields
                }
                println(
                    "Java ${Runtime.version().feature()} bytecode verification passed: ${patched.size} patched classes",
                )
            }
        }
    }

    /** ordinal 针对固定原版布局；升级 Slick 时必须同时核对字段写点，避免序号漂移静默改变早退。 */
    private fun verifySafeBlockCleanup(reader: ClassReader) {
        val node = ClassNode().also { reader.accept(it, 0) }
        val instructions = node.methods.single { it.name == "leaveSafeBlock" && it.desc == "()V" }
            .instructions.filter { it.opcode >= 0 }
        val returns = instructions.indices.filter { instructions[it].opcode == Opcodes.RETURN }
        fun writeIndex(name: String, descriptor: String) = instructions.indices.single { index ->
            val instruction = instructions[index]
            instruction is FieldInsnNode && instruction.opcode == Opcodes.PUTSTATIC &&
                instruction.owner == node.name && instruction.name == name && instruction.desc == descriptor
        }
        val restored = writeIndex("inSafe", "Z")
        val cleared = writeIndex("lastUsed", "Lorg/newdawn/slick/opengl/Texture;")
        check(returns.size == 2 && returns[0] < restored && restored < cleared && cleared < returns[1] &&
            instructions[restored - 1].opcode == Opcodes.ICONST_0 &&
            instructions[cleared - 1].opcode == Opcodes.ACONST_NULL) {
            "SlickCallable.leaveSafeBlock layout changed: expected cleanup only after restoring inSafe"
        }
    }

    /** 登记必须紧随 FBO 写入，不能延后到可能抛错的纹理创建或附件检查之后。 */
    private fun verifyFramebufferRegistration(reader: ClassReader) {
        val node = ClassNode().also { reader.accept(it, 0) }
        val instructions = node.methods.single { it.name == "init" && it.desc == "()V" }
            .instructions.filter { it.opcode >= 0 }
        val assigned = instructions.indexOf(instructions.filterIsInstance<FieldInsnNode>().single {
            it.opcode == Opcodes.PUTFIELD && it.owner == node.name && it.name == "FBO" && it.desc == "I"
        })
        val registration = instructions.filterIsInstance<MethodInsnNode>().single {
            it.owner == "kim/der/relaycn/rwforlwjglc/runtime/TextureResources" && it.name == "trackFramebuffer"
        }
        val loads = instructions.drop(assigned + 1).take(2)
        val field = instructions.getOrNull(assigned + 3) as? FieldInsnNode
        check(loads.size == 2 && loads.all { it is VarInsnNode && it.opcode == Opcodes.ALOAD && it.`var` == 0 } &&
            field?.opcode == Opcodes.GETFIELD && field.owner == node.name && field.name == "FBO" && field.desc == "I" &&
            instructions.getOrNull(assigned + 4) === registration && registration.opcode == Opcodes.INVOKESTATIC &&
            registration.desc == "(Ljava/lang/Object;I)V") {
            "FBOGraphics.init must register this and the allocated FBO immediately after assignment"
        }
    }
}
