package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

/** 将原版桌面代码中的 LWJGL 2 类型和方法描述符改写为 LWJGL 3 调用。 */
object LegacyBindings {
    /** 以 JVM 内部名为键，将旧版类型映射到 LWJGL 3 或桌面兼容层。 */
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
    /** 原版纹理类，其静态资源列表及对外字段引用需要一同改写。 */
    private const val RESOURCE_TYPE = "com/corrodinggames/rts/java/s"
    /** 替换资源列表的弱引用容器，字段描述符与调用目标必须使用同一类型。 */
    private const val RESOURCE_LIST = "kim/der/relaycn/rwforlwjglc/runtime/WeakResourceList"

    /**
     * 在离屏补丁之后适配类型、字段描述符及旧版图形与音频调用。
     *
     * @param bytes 单个类的字节码。
     * @return 命中映射时返回改写结果，未命中时原样返回输入数组。
     */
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
            },
            0,
        )
        return if (changed) writer.toByteArray() else bytes
    }
}
