package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.AsmRegistry
import kim.der.relaycn.asm.transformer.AsmProcessor
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

object GamePatcher {
    private const val ORIGINAL_SHA256 = "8a550a37e2d8a5430866090d4e7d5892f9010b47f52a5a09350fc66c620deec9"
    private val replacedLibraries =
        setOf("lwjgl.jar", "lwjgl_util.jar", "lwjgl_util_applet.jar", "jinput.jar", "natives-linux.jar", "jnlp.jar")

    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 4) { "Expected original directory, output JAR, compiled directories and dependencies" }
        val original = Path.of(args[0]).toRealPath()
        val output = Path.of(args[1]).toAbsolutePath().normalize()
        val existingParent = generateSequence(output.parent) { it.parent }.first { Files.exists(it) }.toRealPath()
        require(!output.startsWith(original) && !existingParent.startsWith(original)) {
            "Output cannot be in original directory"
        }
        Files.createDirectories(output.parent)
        require(!output.parent.toRealPath().startsWith(original)) { "Output cannot be in original directory" }
        val originalJar = original.resolve("game-lib.jar")
        val hash = Files.newInputStream(originalJar).use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) {
                    break
                }
                digest.update(buffer, 0, count)
            }
            HexFormat.of().formatHex(digest.digest())
        }
        check(hash == ORIGINAL_SHA256) { "Unsupported original game-lib.jar SHA-256: $hash" }
        val entries = sortedMapOf<String, ByteArray>()
        val report = mutableListOf<String>()
        val originals = listOf(originalJar) + Files.list(original.resolve("libs")).use { paths ->
            paths.filter { it.toString().endsWith(".jar") }.sorted().toList()
        }
        AsmRegistry.register(StartupMixin::class.java)
        AsmRegistry.register(AudioCloseMixin::class.java)
        AsmRegistry.register(UiFrameMixin::class.java)
        AsmRegistry.register(TextureMixin::class.java)
        val processor = AsmProcessor()
        URLClassLoader(originals.map { it.toUri().toURL() }.toTypedArray(), javaClass.classLoader).use { hierarchy ->
            for (path in originals) {
                if (path.fileName.toString() in replacedLibraries) {
                    continue
                }
                JarFile(path.toFile()).use { jar ->
                    for (entry in jar.entries().asSequence()) {
                        if (entry.isDirectory || skip(entry.name)) {
                            continue
                        }
                        val bytes = jar.getInputStream(entry).use { it.readAllBytes() }
                        val result = if (entry.name.endsWith(".class")) {
                            val type = entry.name.removeSuffix(".class")
                            val transformed = LegacyBindings.stripUnusedMixinFields(
                                processor.transform(type, bytes, hierarchy),
                            )
                            val patched = LegacyBindings.remap(OffscreenBindings.apply(type, transformed))
                            if (!bytes.contentEquals(patched)) {
                                check(
                                    !type.startsWith("com/corrodinggames/rts/game/") &&
                                        !type.startsWith("com/corrodinggames/rts/gameFramework/j/"),
                                ) {
                                    "Forbidden gameplay/network change: $type"
                                }
                                report.add("PATCH ${entry.name}")
                            }
                            patched
                        } else {
                            bytes
                        }
                        entries.putIfAbsent(entryName(path, entry.name), result)
                    }
                }
            }
        }
        for (dependency in args.drop(3)) {
            val path = Path.of(dependency)
            JarFile(path.toFile()).use { jar ->
                for (entry in jar.entries().asSequence()) {
                    if (!entry.isDirectory && !skip(entry.name)) {
                        val bytes = jar.getInputStream(entry).use { it.readAllBytes() }
                        val name = entryName(path, entry.name)
                        if (name.startsWith("META-INF/services/") && name in entries) {
                            val existing = entries.getValue(name).decodeToString().lineSequence()
                            val added = bytes.decodeToString().lineSequence()
                            entries[name] = (existing + added)
                                .filter { it.isNotBlank() }
                                .distinct()
                                .joinToString("\n", postfix = "\n")
                                .encodeToByteArray()
                        } else {
                            entries[name] = bytes
                        }
                    }
                }
            }
        }
        for (directory in args[2].split(File.pathSeparatorChar)) {
            val root = Path.of(directory)
            if (!Files.isDirectory(root)) {
                continue
            }
            Files.walk(root).use { paths ->
                for (path in paths.filter { Files.isRegularFile(it) }.sorted().toList()) {
                    entries[root.relativize(path).toString().replace('\\', '/')] = Files.readAllBytes(path)
                }
            }
        }
        // Rocket 和 Steam 沿用游戏目录里的 DLL，LWJGL 的 DLL 由 Maven 依赖提供。
        Files.list(original).use { paths ->
            for (path in paths.filter { it.toString().endsWith(".dll") }.sorted().toList()) {
                val name = path.fileName.toString()
                if (name.startsWith("lwjgl") || name.startsWith("OpenAL") || name.startsWith("jinput")) {
                    continue
                }
                entries["natives/windows-x64/$name"] = Files.readAllBytes(path)
            }
        }
        val patchedCount = report.size
        report.addAll(listOf("ASM-Framework=0.0.2", "LWJGL=3.4.3", "original.sha256=$hash"))
        entries["META-INF/rw-patches.txt"] = report.joinToString("\n").toByteArray()
        val temporary = output.resolveSibling("${output.fileName}.tmp")
        JarOutputStream(Files.newOutputStream(temporary)).use { jar ->
            for ((name, bytes) in entries) {
                jar.putNextEntry(JarEntry(name).apply { time = 0 })
                jar.write(bytes)
                jar.closeEntry()
            }
        }
        Files.move(temporary, output, REPLACE_EXISTING)
        Files.write(output.resolveSibling("patches.txt"), report)
        println("Patched runtime: $output; ${entries.size} entries, $patchedCount patched classes")
    }

    // 不同依赖常有同名的 LICENSE 或 NOTICE，按来源分目录存放。
    private fun entryName(jar: Path, name: String): String = if (name.substringAfterLast('/').uppercase().let {
            it.startsWith("LICENSE") || it.startsWith("NOTICE") ||
                it.startsWith("COPYING")
        }
    ) {
        "META-INF/licenses/${jar.fileName}/$name"
    } else {
        name
    }

    private fun skip(name: String): Boolean =
        name.startsWith("java/") || name.startsWith("javax/") || name.startsWith("sun/") ||
            name == "META-INF/MANIFEST.MF" || name == "META-INF/INDEX.LIST" || name.endsWith("module-info.class") ||
            Regex("META-INF/[^/]+\\.(SF|RSA|DSA)").matches(name)
}
