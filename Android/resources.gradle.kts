import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipFile

// 原 APK 保留资源 ID；官方 AAR 的资源与 R 类必须一起编译，不能仅抽取 classes.jar。
val sdk = providers.gradleProperty("androidSdk").orElse(providers.environmentVariable("ANDROID_HOME"))
val buildTools = providers.gradleProperty("androidBuildTools").orElse("35.0.0")
val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
val aapt = sdk.map { File(it, "build-tools/${buildTools.get()}/aapt2$suffix") }
val platform = sdk.map { File(it, "platforms/android-35/android.jar") }
val original = providers.gradleProperty("originalApk")
val apktool = providers.gradleProperty("apktoolJar").map { rootProject.file(it) }
    .orElse(rootProject.layout.projectDirectory.file(".cache/tools/apktool-2.12.1.jar").asFile)
val apktoolHash = "66cf4524a4a45a7f56567d08b2c9b6ec237bcdd78cee69fd4a59c8a0243aeafa"
val normalized = layout.buildDirectory.file("resources/original-normalized.apk")
val decoded = layout.buildDirectory.dir("resources/decoded")
val combined = layout.buildDirectory.dir("resources/combined")
val compiled = layout.buildDirectory.file("resources/compiled.zip")
val linked = layout.buildDirectory.file("resources/linked.apk")
val generated = layout.buildDirectory.dir("generated/resources")
val packages = layout.buildDirectory.file("resources/packages.txt")
val androidBackend = configurations.getByName("androidBackend")
val androidApplicationId: String by extra

tasks.register("prepareApktool") {
    outputs.file(apktool)
    // 每次使用缓存前都核对摘要，不能由 Gradle 的 UP-TO-DATE 跳过完整性校验。
    outputs.upToDateWhen { false }
    doLast {
        val target = apktool.get()
        if (!target.isFile) {
            if (providers.gradleProperty("apktoolJar").isPresent || gradle.startParameter.isOffline) {
                throw GradleException("Missing Apktool 2.12.1: $target; supply -PapktoolJar=<jar>")
            }
            target.parentFile.mkdirs()
            val temporary = File(target.parentFile, "${target.name}.download")
            try {
                val process = ProcessBuilder("curl", "--fail", "--location", "--silent", "--show-error",
                    "--connect-timeout", "30", "--max-time", "300", "--output", temporary.absolutePath,
                    "https://github.com/iBotPeaches/Apktool/releases/download/v2.12.1/apktool_2.12.1.jar")
                    .inheritIO().start()
                if (process.waitFor() != 0) {
                    throw GradleException("Apktool download failed; supply -PapktoolJar=<jar>")
                }
                if (HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(temporary.readBytes())) != apktoolHash) {
                    throw GradleException("Apktool SHA-256 mismatch")
                }
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temporary.delete()
            }
        }
        if (HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(target.readBytes())) != apktoolHash) {
            throw GradleException("Apktool SHA-256 mismatch")
        }
    }
}

tasks.register<Exec>("normalizeResources") {
    inputs.files(original, aapt)
    outputs.file(normalized)
    doFirst {
        normalized.get().asFile.parentFile.mkdirs()
        // 1.15-ZX 的 attr 类型名为 c；aapt2 可恢复标准名称，ID 在链接后逐项核对。
        commandLine(aapt.get(), "optimize", "-o", normalized.get().asFile, file(original.get()))
    }
}
tasks.register<JavaExec>("decodeResources") {
    dependsOn("normalizeResources", "prepareApktool")
    classpath = files(apktool)
    mainClass = "brut.apktool.Main"
    inputs.files(normalized, apktool)
    outputs.dir(decoded)
    doFirst {
        args = listOf("decode", "--no-src", "--no-assets", "--force", "--output",
            decoded.get().asFile.absolutePath, normalized.get().asFile.absolutePath)
    }
}
tasks.register<Sync>("mergeResources") {
    dependsOn("decodeResources")
    from(decoded.map { it.dir("res") })
    into(combined)
    inputs.files(androidBackend)
    outputs.file(packages)
    doLast {
        val namespaces = linkedSetOf<String>()
        androidBackend.files.filter { it.name.endsWith(".aar") }.sorted().forEach { aar ->
            ZipFile(aar).use { zip ->
                val manifest = zip.getEntry("AndroidManifest.xml")
                val xml = zip.getInputStream(manifest).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val match = Regex("\\bpackage\\s*=\\s*\"([^\"]+)\"").find(xml)
                    ?: throw GradleException("AAR manifest package missing: ${aar.name}")
                namespaces.add(match.groupValues[1])
                zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("res/") }.forEach { entry ->
                    var path = entry.name.substring(4)
                    // 不同 AAR 的 values.xml 文件名相同，资源名由 aapt2 统一查重。
                    if (path.startsWith("values")) {
                        val slash = path.indexOf('/')
                        path = path.substring(0, slash + 1) + aar.name.replace(Regex("[^A-Za-z0-9_]"), "_") +
                            "_" + path.substring(slash + 1)
                    }
                    val target = File(combined.get().asFile, path)
                    val bytes = zip.getInputStream(entry).use { it.readAllBytes() }
                    if (target.exists() && !target.readBytes().contentEquals(bytes)) {
                        throw GradleException("Conflicting Android resource: $path")
                    }
                    target.parentFile.mkdirs()
                    target.writeBytes(bytes)
                }
            }
        }
        packages.get().asFile.writeText(namespaces.joinToString(":"), Charsets.UTF_8)
    }
}
tasks.register<Exec>("compileResources") {
    dependsOn("mergeResources")
    inputs.dir(combined)
    inputs.file(aapt)
    outputs.file(compiled)
    doFirst { commandLine(aapt.get(), "compile", "--dir", combined.get().asFile, "-o", compiled.get().asFile) }
}
tasks.register<Exec>("linkResources") {
    dependsOn("compileResources")
    inputs.files(compiled, packages, decoded.map { it.file("AndroidManifest.xml") }, platform, original, aapt)
    inputs.property("applicationId", androidApplicationId)
    outputs.file(linked)
    outputs.dir(generated)
    doFirst {
        delete(generated)
        generated.get().asFile.mkdirs()
        commandLine(aapt.get(), "link", "-o", linked.get().asFile,
            "--manifest", decoded.get().file("AndroidManifest.xml").asFile, "-I", platform.get(),
            "--java", generated.get().asFile, "--custom-package", "kim.der.relaycn.rwgdx.resources",
            "--rename-manifest-package", androidApplicationId, "--rename-resources-package", androidApplicationId,
            "--extra-packages", packages.get().asFile.readText(Charsets.UTF_8), "--auto-add-overlay", compiled.get().asFile)
    }
    doLast {
        fun resourceIds(apk: File): Map<String, String> {
            val process = ProcessBuilder(aapt.get().absolutePath, "dump", "resources", apk.absolutePath)
                .redirectErrorStream(true).start()
            val text = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (process.waitFor() != 0) throw GradleException("Resource audit failed: $text")
            // aapt2 会在公开资源行追加 PUBLIC；只允许横向空白，避免跨行吞掉下一条资源。
            val result = Regex("(?m)^[\\t ]*resource (0x[0-9a-f]+) ([^\\s]+)(?:[\\t ]+PUBLIC)?[\\t ]*\\r?$")
                .findAll(text).associate { match ->
                    // 应用包名可变，资源 type/name 与整数 ID 必须保留。
                    match.groupValues[2].substringAfterLast(':') to match.groupValues[1]
                }
            if (result.isEmpty()) throw GradleException("No resource IDs found: $apk")
            return result
        }
        val before = resourceIds(file(original.get()))
        val after = resourceIds(linked.get().asFile)
        before.forEach { (name, id) ->
            if (after[name] != id) throw GradleException("Original resource ID changed: $name $id -> ${after[name]}")
        }
        logger.lifecycle("Android resource audit passed: ${before.size} original IDs preserved")
    }
}

val preserved = layout.buildDirectory.file("resources/resources.arsc")
tasks.register<JavaExec>("preserveTranslationResources") {
    dependsOn("linkResources")
    classpath = configurations.getByName("gameTools")
    mainClass = "kim.der.relaycn.rwframework.pe.AndroidResourceTable"
    inputs.files(original, linked)
    outputs.file(preserved)
    doFirst { args(file(original.get()).absolutePath, linked.get().asFile.absolutePath, preserved.get().asFile.absolutePath) }
}

extensions.getByType<SourceSetContainer>().named("main") { java.srcDir(generated) }
tasks.named("compileJava") { dependsOn("linkResources") }
tasks.named("compileKotlin") { dependsOn("linkResources") }
extra["linkedAndroidResources"] = linked
extra["preservedAndroidResourceTable"] = preserved
