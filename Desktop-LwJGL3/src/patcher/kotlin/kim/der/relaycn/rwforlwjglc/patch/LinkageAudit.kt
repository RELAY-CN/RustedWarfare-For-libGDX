package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import java.util.jar.JarFile

/** 按 JVM 描述符检查游戏和 Slick 引用的 LWJGL 方法与字段。 */
object LinkageAudit {
    @JvmStatic
    fun main(args: Array<String>) {
        val classes = mutableMapOf<String, ClassNode>()
        JarFile(args.single()).use { jar ->
            for (entry in jar.entries().asSequence()) {
                if (!entry.name.endsWith(".class") || entry.name.startsWith("META-INF/versions/")) {
                    continue
                }
                val node = ClassNode()
                jar.getInputStream(entry).use {
                    ClassReader(it).accept(
                        node,
                        ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
                    )
                }
                classes[node.name] = node
            }
        }
        val missing = sortedSetOf<String>()
        var count = 0
        for (type in classes.values) {
            if (!type.name.startsWith("com/") && !type.name.startsWith("org/newdawn/") &&
                !type.name.startsWith("org/lwjgl/util/") && !type.name.startsWith("kim/der/relaycn/rwforlwjglc/") &&
                !type.name.startsWith("kim/der/relaycn/rwframework/")
            ) {
                continue
            }
            for (method in type.methods) {
                for (instruction in method.instructions) {
                    if (instruction is MethodInsnNode && binding(instruction.owner)) {
                        count++
                        if (!methodExists(classes, instruction.owner, instruction.name, instruction.desc)) {
                            missing.add("${type.name} -> ${instruction.owner}.${instruction.name}${instruction.desc}")
                        }
                        val target = classes[instruction.owner]
                        if (target != null && (target.access and Opcodes.ACC_INTERFACE != 0) != instruction.itf) {
                            missing.add("Interface mismatch: ${type.name} -> ${instruction.owner}")
                        }
                    }
                    if (instruction is FieldInsnNode && binding(instruction.owner) &&
                        !fieldExists(classes, instruction.owner, instruction.name, instruction.desc)
                    ) {
                        missing.add("${type.name} -> ${instruction.owner}.${instruction.name}:${instruction.desc}")
                    }
                }
            }
        }
        check(missing.isEmpty()) { "Unresolved native bindings:\n${missing.joinToString("\n")}" }
        println("Native linkage audit passed: $count calls")
    }

    private fun binding(owner: String) =
        owner.startsWith("org/lwjgl/") || owner.startsWith("kim/der/relaycn/rwforlwjglc/compat/") ||
            owner.startsWith("kim/der/relaycn/rwframework/")

    private fun methodExists(
        classes: Map<String, ClassNode>,
        owner: String?,
        name: String,
        descriptor: String,
    ): Boolean {
        if (owner == null) {
            return false
        }
        val type = classes[owner]
        if (type == null) {
            if (!owner.startsWith("java/")) {
                return false
            }
            val javaType = Class.forName(owner.replace('/', '.'))
            return if (name == "<init>") {
                javaType.declaredConstructors.any { org.objectweb.asm.Type.getConstructorDescriptor(it) == descriptor }
            } else {
                javaType.methods.any { it.name == name && org.objectweb.asm.Type.getMethodDescriptor(it) == descriptor }
            }
        }
        return type.methods.any { it.name == name && it.desc == descriptor } ||
            (
                name != "<init>" && (
                    methodExists(classes, type.superName, name, descriptor) ||
                        type.interfaces.any { methodExists(classes, it, name, descriptor) }
                    )
                )
    }

    private fun fieldExists(
        classes: Map<String, ClassNode>,
        owner: String?,
        name: String,
        descriptor: String,
    ): Boolean {
        val type = classes[owner] ?: return false
        return type.fields.any { it.name == name && it.desc == descriptor } ||
            fieldExists(classes, type.superName, name, descriptor) ||
            type.interfaces.any { fieldExists(classes, it, name, descriptor) }
    }
}
