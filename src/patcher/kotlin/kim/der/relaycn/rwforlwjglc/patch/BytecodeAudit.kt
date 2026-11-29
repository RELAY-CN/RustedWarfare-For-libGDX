package kim.der.relaycn.rwforlwjglc.patch

import org.objectweb.asm.ClassReader
import org.objectweb.asm.util.CheckClassAdapter
import java.io.PrintWriter
import java.io.StringWriter
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.jar.JarFile

/** 用游戏运行包自己的类加载器校验补丁。 */
object BytecodeAudit {
    @JvmStatic
    fun main(args: Array<String>) {
        check(Runtime.version().feature() == 17) { "Bytecode audit must run on Java 17" }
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
                        CheckClassAdapter.verify(ClassReader(input), loader, false, PrintWriter(diagnostics))
                    }
                    check(diagnostics.toString().isBlank()) { "$name\n$diagnostics" }
                    // 解析成员签名时也会加载其中引用的类。此处只校验，不初始化游戏。
                    val type = Class.forName(name.removeSuffix(".class").replace('/', '.'), false, loader)
                    type.declaredMethods
                    type.declaredConstructors
                    type.declaredFields
                }
                println("Java 17 bytecode verification passed: ${patched.size} patched classes")
            }
        }
    }
}
