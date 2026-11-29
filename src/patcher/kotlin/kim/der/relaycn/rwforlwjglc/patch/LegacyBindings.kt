package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode

/** 将原版桌面代码中的 LWJGL 2 类型和方法描述符改写为 LWJGL 3 调用。 */
object LegacyBindings {
    private val types = buildMap {
        put("org/lwjgl/opengl/GLContext", "org/lwjgl/opengl/GL")
        put("org/lwjgl/opengl/ContextCapabilities", "org/lwjgl/opengl/GLCapabilities")
        for (name in listOf("Display", "DisplayMode", "PixelFormat", "Drawable", "Pbuffer", "RenderTexture")) {
            put("org/lwjgl/opengl/$name", "kim/der/relaycn/rwforlwjglc/compat/$name")
        }
        for (name in listOf("Mouse", "Keyboard", "Cursor", "Controller", "Controllers")) {
            put("org/lwjgl/input/$name", "kim/der/relaycn/rwforlwjglc/compat/$name")
        }
        put("org/lwjgl/Sys", "kim/der/relaycn/rwforlwjglc/compat/Sys")
        put("org/lwjgl/LWJGLUtil", "kim/der/relaycn/rwforlwjglc/compat/Sys")
        put("org/lwjgl/LWJGLException", "kim/der/relaycn/rwforlwjglc/compat/LWJGLException")
        put("org/lwjgl/openal/AL", "kim/der/relaycn/rwforlwjglc/compat/AL")
        put("org/lwjgl/openal/OpenALException", "kim/der/relaycn/rwforlwjglc/compat/NativeException")
        put("org/lwjgl/opengl/OpenGLException", "kim/der/relaycn/rwforlwjglc/compat/NativeException")
    }
    private const val RESOURCE_TYPE = "com/corrodinggames/rts/java/s"
    private const val RESOURCE_LIST = "kim/der/relaycn/rwforlwjglc/runtime/WeakResourceList"

    fun stripUnusedMixinFields(bytes: ByteArray): ByteArray {
        val node = ClassNode()
        ClassReader(bytes).accept(node, 0)
        val changed = node.fields.removeIf { field ->
            if (!field.name.startsWith("\$asmInstance\$") ||
                !field.desc.startsWith("Lkim/der/relaycn/rwforlwjglc/patch/")
            ) {
                false
            } else {
                // 内联后的 handler 不应再引用补丁类，打包前移除框架生成的空字段。
                for (method in node.methods) {
                    for (instruction in method.instructions) {
                        check(
                            instruction !is FieldInsnNode || instruction.owner != node.name ||
                                instruction.name != field.name,
                        ) {
                            "Build-only mixin escaped into runtime: ${node.name}.${field.name}"
                        }
                    }
                }
                true
            }
        }
        if (!changed) {
            return bytes
        }
        return ClassWriter(0).also { node.accept(it) }.toByteArray()
    }

    fun remap(bytes: ByteArray): ByteArray {
        val reader = ClassReader(bytes)
        val writer = ClassWriter(0)
        var changed = false
        val mapper = object : Remapper(Opcodes.ASM9) {
            override fun map(name: String): String {
                val mapped = when {
                    reader.className == RESOURCE_TYPE && name == "java/util/ArrayList" -> RESOURCE_LIST
                    reader.className == "org/newdawn/slick/opengl/pbuffer/GraphicsFactory" &&
                        name == "java/util/HashMap" -> "kim/der/relaycn/rwforlwjglc/runtime/OffscreenGraphics"
                    else -> types[name]
                }
                if (mapped != null) {
                    changed = true
                    return mapped
                }
                return name
            }
        }
        reader.accept(
            object : ClassRemapper(writer, mapper) {
                override fun visitMethod(
                    access: Int,
                    name: String,
                    descriptor: String,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor? {
                    if (reader.className == RESOURCE_TYPE && name == "finalize" && descriptor == "()V") {
                        changed = true
                        // GL 上下文属于渲染线程，Finalizer 线程不能释放纹理。
                        return null
                    }
                    return object : MethodVisitor(
                        Opcodes.ASM9,
                        super.visitMethod(access, name, descriptor, signature, exceptions),
                    ) {
                        private var resourceList = false
                        override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                            var desc = descriptor
                            if (owner == RESOURCE_TYPE && name == "y") {
                                desc = "L$RESOURCE_LIST;"
                                changed = true
                                resourceList = true
                            }
                            super.visitFieldInsn(opcode, owner, name, desc)
                        }
                        override fun visitMethodInsn(
                            opcode: Int,
                            owner: String,
                            name: String,
                            descriptor: String,
                            isInterface: Boolean,
                        ) {
                            var code = opcode
                            var type = owner
                            var method = name
                            var interfaceCall = isInterface
                            if (resourceList && type == "java/util/ArrayList") {
                                type = RESOURCE_LIST
                                resourceList = false
                                changed = true
                            }
                            if (type == "org/lwjgl/input/Controller" && code == Opcodes.INVOKEINTERFACE) {
                                code = Opcodes.INVOKEVIRTUAL
                                interfaceCall = false
                                changed = true
                            }
                            if (type == "org/lwjgl/opengl/GL11") {
                                method = when (name) {
                                    "glGetFloat" -> "glGetFloatv"
                                    "glGetInteger" -> "glGetIntegerv"
                                    "glLight" -> "glLightfv"
                                    "glMaterial" -> "glMaterialfv"
                                    "glLoadMatrix" -> "glLoadMatrixf"
                                    else -> name
                                }
                                if (name in setOf("glVertexPointer", "glColorPointer", "glTexCoordPointer") &&
                                    descriptor == "(IILjava/nio/FloatBuffer;)V"
                                ) {
                                    type = "kim/der/relaycn/rwforlwjglc/compat/LegacyGL"
                                    changed = true
                                }
                            }
                            if (type == "org/lwjgl/opengl/GL20" && name == "glGetActiveUniform") {
                                type = "kim/der/relaycn/rwforlwjglc/compat/LegacyGL"
                                changed = true
                            }
                            if (type == "org/lwjgl/openal/AL10") {
                                method =
                                    when (name) {
                                        "alListener" -> "alListenerfv"
                                        "alSource" -> "alSourcefv"
                                        else -> name
                                    }
                            }
                            if (method != name) {
                                changed = true
                            }
                            super.visitMethodInsn(code, type, method, descriptor, interfaceCall)
                        }
                    }
                }
                override fun visitField(
                    access: Int,
                    name: String,
                    descriptor: String,
                    signature: String?,
                    value: Any?,
                ): FieldVisitor? {
                    var flags = access
                    if (reader.className.endsWith("/ThreadedWrappingAudioInputStream") &&
                        name in setOf("isClosed", "sourceEnded")
                    ) {
                        flags = flags or Opcodes.ACC_VOLATILE
                        changed = true
                    }
                    return super.visitField(flags, name, descriptor, signature, value)
                }
            },
            0,
        )
        return if (changed) writer.toByteArray() else bytes
    }
}
