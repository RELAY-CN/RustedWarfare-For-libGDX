import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins { kotlin("jvm") }

val gameTools by configurations.creating
val androidBackend by configurations.creating
val androidNatives by configurations.creating
val backendPatchTools by configurations.creating
val androidApplicationId by extra("com.corrodinggames.rts.relaycn.libgdx")
val nativeAbis = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
val gdxVersion = BuildDependencies.GDX_VERSION
val sdkRoot = providers.gradleProperty("androidSdk").orElse(providers.environmentVariable("ANDROID_HOME"))
repositories {
    google {
        content { includeGroup("com.android.tools.smali"); includeGroupByRegex("androidx\\..*") }
        metadataSources { mavenPom(); artifact(); ignoreGradleMetadataRedirection() }
    }
}
dependencies {
    backendPatchTools("org.ow2.asm:asm-tree:9.9.1")
    implementation(project(":Core"))
    implementation(project(":RmlUi"))
    runtimeOnly(project(":Plugin-ClassicUi"))
    gameTools(BuildDependencies.framework(project, "API-Mobile-Hook"))
    androidBackend("com.badlogicgames.gdx:gdx-backend-android:$gdxVersion") {
        exclude(group = "com.badlogicgames.gdx", module = "gdx")
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.jetbrains", module = "annotations")
    }
    // POM 解析取得的是 Kotlin 元数据包，AndroidX 的实际注解类在 JVM 制品中。
    androidBackend("androidx.annotation:annotation-jvm:1.6.0") { isTransitive = false }
    nativeAbis.forEach { abi ->
        androidNatives("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-$abi")
        androidNatives("com.badlogicgames.gdx:gdx-freetype-platform:$gdxVersion:natives-$abi")
    }
    compileOnly(files(providers.gradleProperty("originalAndroidJar")))
    compileOnly(files(sdkRoot.map { File(it, "platforms/android-35/android.jar") }))
}

val androidLibraries = layout.buildDirectory.dir("android-libraries")
val androidGl by tasks.registering {
    inputs.files(androidBackend)
    outputs.dir(androidLibraries)
    doLast {
        delete(androidLibraries)
        androidBackend.files.filter { it.name.endsWith(".aar") }.forEach { dependency ->
            copy {
                from(zipTree(dependency))
                include("classes.jar", "libs/*.jar")
                into(File(androidLibraries.get().asFile, dependency.name))
            }
        }
    }
}
val backendPatchClasses = layout.buildDirectory.dir("backend-patcher")
val compileBackendPatch by tasks.registering(JavaCompile::class) {
    source(fileTree("tools") { include("*.java") })
    classpath = backendPatchTools
    destinationDirectory = backendPatchClasses
    options.release = 17
    sourceCompatibility = "17"
    targetCompatibility = "17"
    options.encoding = "UTF-8"
}
val patchedBackend = layout.buildDirectory.file("patched-backend/gdx-backend-android.jar")
val patchAndroidBackend by tasks.registering(JavaExec::class) {
    dependsOn(androidGl, compileBackendPatch)
    classpath = files(backendPatchClasses) + backendPatchTools
    mainClass = "PatchAndroidBackend"
    inputs.dir(androidLibraries)
    inputs.files(compileBackendPatch)
    outputs.file(patchedBackend)
    doFirst {
        val originalBackend = fileTree(androidLibraries) { include("gdx-backend-android-*/classes.jar") }.singleFile
        args(originalBackend.absolutePath, patchedBackend.get().asFile.absolutePath)
    }
}
val mainSource = sourceSets.main.get()
val backendPatchTestClasses = layout.buildDirectory.dir("backend-patcher-test")
val compileBackendPatchTest by tasks.registering(JavaCompile::class) {
    dependsOn(compileBackendPatch, tasks.compileKotlin)
    source(fileTree("tools-test") { include("*.java") })
    classpath = files(backendPatchClasses, mainSource.output) + backendPatchTools + configurations.compileClasspath.get()
    destinationDirectory = backendPatchTestClasses
    options.release = 17
    sourceCompatibility = "17"
    targetCompatibility = "17"
    options.encoding = "UTF-8"
}
val backendPatchTest by tasks.registering(JavaExec::class) {
    dependsOn(patchAndroidBackend, compileBackendPatchTest, tasks.compileKotlin)
    classpath = files(backendPatchClasses, backendPatchTestClasses, mainSource.output) +
        backendPatchTools + configurations.runtimeClasspath.get()
    mainClass = "AndroidBackendPatchTest"
    doFirst {
        args(fileTree(androidLibraries) { include("gdx-backend-android-*/classes.jar") }.singleFile.absolutePath,
            patchedBackend.get().asFile.absolutePath,
            layout.buildDirectory.file("backend-patcher-test/rejected.jar").get().asFile.absolutePath)
    }
}
val clientLifecycleTest by tasks.registering(JavaExec::class) {
    dependsOn(compileBackendPatchTest)
    classpath = files(backendPatchTestClasses, mainSource.output) + configurations.compileClasspath.get()
    mainClass = "AndroidGameClientTest"
}
val audioFilesTest by tasks.registering(JavaExec::class) {
    dependsOn(compileBackendPatchTest)
    classpath = files(backendPatchTestClasses, mainSource.output) + backendPatchTools + configurations.compileClasspath.get()
    mainClass = "AndroidAudioFilesTest"
}
val gameContentTest by tasks.registering(JavaExec::class) {
    dependsOn(compileBackendPatchTest)
    classpath = files(backendPatchTestClasses, mainSource.output) + configurations.compileClasspath.get()
    mainClass = "AndroidGameContentTest"
}
tasks.check { dependsOn(backendPatchTest, clientLifecycleTest, audioFilesTest, gameContentTest) }

// 各依赖保留独立 JAR，R8 分别读取其规则并检查重复类，避免展平时丢失元数据。
dependencies {
    implementation(files(provider {
        androidBackend.files.filter { it.name.endsWith(".jar") } +
            fileTree(androidLibraries) {
                include("**/*.jar")
                exclude("gdx-backend-android-*/classes.jar")
            }.files + patchedBackend.get().asFile
    }).builtBy(patchAndroidBackend))
}
apply(from = "resources.gradle.kts")
val linkedAndroidResources: Provider<RegularFile> by extra
val preservedAndroidResourceTable: Provider<RegularFile> by extra
val ndkRoot = providers.gradleProperty("androidNdk").orElse(providers.environmentVariable("ANDROID_NDK_HOME"))
    .orElse(sdkRoot.map { File(it, "ndk/28.2.13676358").path })
val cmake = providers.gradleProperty("cmakeExecutable").orElse("cmake")
val nativeSource = project(":RmlUi").file("Native")
val androidRmlLibraries = nativeAbis.associateWith { abi ->
    val buildDir = project(":RmlUi").layout.buildDirectory.dir("android/$abi").get().asFile
    val suffix = abi.replace(Regex("[^A-Za-z0-9]"), "_")
    val configure = tasks.register<Exec>("configureRmlUi_$suffix") {
        inputs.dir(nativeSource)
        inputs.property("ndk", ndkRoot)
        inputs.property("cmake", cmake)
        inputs.property("ninja", providers.gradleProperty("ninjaExecutable").orElse(""))
        inputs.property("rmluiSourceDir", providers.gradleProperty("rmluiSourceDir").orElse(""))
        inputs.property("freetypeSourceDir", providers.gradleProperty("freetypeSourceDir").orElse(""))
        outputs.file(File(buildDir, "CMakeCache.txt"))
        doFirst {
            val toolchain = File(ndkRoot.get(), "build/cmake/android.toolchain.cmake")
            commandLine(cmake.get(), "-S", nativeSource, "-B", buildDir, "-G", "Ninja",
                "-DCMAKE_TOOLCHAIN_FILE=$toolchain", "-DANDROID_ABI=$abi", "-DANDROID_PLATFORM=android-21",
                "-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=Release",
                "-DRMLUI_SOURCE_DIR=${providers.gradleProperty("rmluiSourceDir").getOrElse("")}",
                "-DFETCHCONTENT_SOURCE_DIR_FREETYPE=${providers.gradleProperty("freetypeSourceDir").getOrElse("")}")
            providers.gradleProperty("ninjaExecutable").orNull?.let { args("-DCMAKE_MAKE_PROGRAM=$it") }
        }
    }
    val library = File(buildDir, "librw_rmlui.so")
    val build = tasks.register<Exec>("buildRmlUi_$suffix") {
        dependsOn(configure)
        // Ninja 跟踪原生依赖和本地源码，并在所有输入未变时直接返回。
        commandLine(cmake.get(), "--build", buildDir, "--target", "rw_rmlui", "--parallel", "4")
    }
    files(library).builtBy(build)
}
val sdkTools = providers.gradleProperty("androidBuildTools").orElse("35.0.0")
val androidJar = sdkRoot.map { File(it, "platforms/android-35/android.jar") }
val toolsDir = sdkRoot.map { File(it, "build-tools/${sdkTools.get()}") }
val original = providers.gradleProperty("originalApk")
val dex = layout.buildDirectory.file("game/classes.dex")
val manifest = layout.buildDirectory.file("game/AndroidManifest.xml")
val optimized = layout.buildDirectory.file("game/backend.zip")

tasks.register<JavaExec>("patchGame") {
    mainClass = "kim.der.relaycn.rwframework.pe.HostedAndroidApk"
    classpath = gameTools
    inputs.file(original)
    inputs.property("applicationId", androidApplicationId)
    outputs.file(dex)
    outputs.file(manifest)
    doFirst { args(file(original.get()).absolutePath, dex.get().asFile.parentFile.absolutePath, androidApplicationId) }
}
tasks.register<JavaExec>("shrinkBackend") {
    dependsOn(tasks.jar)
    mainClass = "com.android.tools.r8.R8"
    classpath = files(toolsDir.map { File(it, "lib/d8.jar") })
    inputs.files(configurations.runtimeClasspath, tasks.jar.flatMap { it.archiveFile }, androidJar,
        file("backend.pro"), providers.gradleProperty("originalAndroidJar"))
    outputs.file(optimized)
    doFirst {
        optimized.get().asFile.parentFile.mkdirs()
        args = listOf("--release", "--min-api", "21", "--lib", androidJar.get().absolutePath,
            "--lib", file(providers.gradleProperty("originalAndroidJar").get()).absolutePath,
            "--pg-conf", file("backend.pro").absolutePath, "--output", optimized.get().asFile.absolutePath,
            tasks.jar.get().archiveFile.get().asFile.absolutePath) +
            configurations.runtimeClasspath.get().files.map { it.absolutePath }
    }
}
val merged = layout.buildDirectory.dir("merged")
tasks.register<JavaExec>("mergeDex") {
    dependsOn("patchGame", "shrinkBackend")
    mainClass = "com.android.tools.r8.D8"
    classpath = files(toolsDir.map { File(it, "lib/d8.jar") })
    inputs.files(dex, optimized, androidJar)
    outputs.dir(merged)
    doFirst {
        delete(merged)
        merged.get().asFile.mkdirs()
        args("--release", "--min-api", "21", "--lib", androidJar.get().absolutePath,
            "--output", merged.get().asFile.absolutePath, dex.get().asFile.absolutePath, optimized.get().asFile.absolutePath)
    }
}
val unsigned = layout.buildDirectory.file("game/unsigned.apk")
tasks.register("assembleUnsigned") {
    dependsOn("mergeDex", "preserveTranslationResources")
    inputs.files(androidRmlLibraries.values)
    inputs.files(original, manifest, merged, linkedAndroidResources, preservedAndroidResourceTable,
        tasks.jar.flatMap { it.archiveFile }, configurations.runtimeClasspath, androidNatives)
    outputs.file(unsigned)
    doLast {
        val services = linkedMapOf<String, LinkedHashSet<String>>()
        val pluginDeclarations = linkedMapOf<String, ByteArray>()
        (configurations.runtimeClasspath.get().files + tasks.jar.get().archiveFile.get().asFile).forEach { jarFile ->
            ZipFile(jarFile).use { jar ->
                jar.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("META-INF/rw-plugins/") }
                    .forEach { entry ->
                        check(entry.name !in pluginDeclarations) { "Duplicate plugin declaration: ${entry.name}" }
                        pluginDeclarations[entry.name] = jar.getInputStream(entry).use { it.readBytes() }
                    }
                jar.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("META-INF/services/") }
                    .forEach { entry ->
                        jar.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { input ->
                            services.getOrPut(entry.name) { linkedSetOf() }.addAll(input.readLines()
                                .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() })
                        }
                    }
            }
        }
        ZipFile(file(original.get())).use { apk ->
            ZipOutputStream(unsigned.get().asFile.outputStream()).use { out ->
                apk.entries().asSequence().forEach { entry ->
                    if (entry.name.matches(Regex("classes\\d*\\.dex")) || entry.name == "AndroidManifest.xml" ||
                        entry.name == "resources.arsc" || entry.name.startsWith("res/") ||
                        entry.name.startsWith("META-INF/services/") ||
                        entry.name.matches(Regex("(?i)META-INF/(MANIFEST\\.MF|[^/]+\\.(RSA|SF|DSA|EC))"))) return@forEach
                    val copy = ZipEntry(entry.name)
                    if (entry.method == ZipEntry.STORED) {
                        copy.method = ZipEntry.STORED
                        copy.size = entry.size
                        copy.crc = entry.crc
                    }
                    out.putNextEntry(copy)
                    apk.getInputStream(entry).use { it.transferTo(out) }
                    out.closeEntry()
                }
                out.putNextEntry(ZipEntry("AndroidManifest.xml"))
                manifest.get().asFile.inputStream().use { it.transferTo(out) }
                out.closeEntry()
                ZipFile(linkedAndroidResources.get().asFile).use { resources ->
                    resources.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("res/") }
                        .forEach { entry ->
                            val copy = ZipEntry(entry.name)
                            if (entry.method == ZipEntry.STORED) {
                                copy.method = ZipEntry.STORED
                                copy.size = entry.size
                                copy.crc = entry.crc
                            }
                            out.putNextEntry(copy)
                            resources.getInputStream(entry).use { it.transferTo(out) }
                            out.closeEntry()
                        }
                }
                val table = preservedAndroidResourceTable.get().asFile.readBytes()
                val checksum = CRC32().apply { update(table) }
                out.putNextEntry(ZipEntry("resources.arsc").apply {
                    method = ZipEntry.STORED
                    size = table.size.toLong()
                    crc = checksum.value
                })
                out.write(table)
                out.closeEntry()
                fileTree(merged) { include("classes*.dex") }.files.sorted().forEach { file ->
                    out.putNextEntry(ZipEntry(file.name))
                    file.inputStream().use { it.transferTo(out) }
                    out.closeEntry()
                }
                services.forEach { (name, providers) ->
                    out.putNextEntry(ZipEntry(name))
                    out.write((providers.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8))
                    out.closeEntry()
                }
                pluginDeclarations.forEach { (name, bytes) ->
                    out.putNextEntry(ZipEntry(name))
                    out.write(bytes)
                    out.closeEntry()
                }
                androidNatives.files.forEach { nativeJar ->
                    val abi = nativeAbis.find { nativeJar.name.endsWith("natives-$it.jar") }
                        ?: throw GradleException("Unknown native ABI: ${nativeJar.name}")
                    ZipFile(nativeJar).use { jar ->
                        jar.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".so") }.forEach { entry ->
                            out.putNextEntry(ZipEntry("lib/$abi/${entry.name.substringAfterLast('/')}"))
                            jar.getInputStream(entry).use { it.transferTo(out) }
                            out.closeEntry()
                        }
                    }
                }
                androidRmlLibraries.forEach { (abi, libraries) ->
                    val library = libraries.singleFile
                    out.putNextEntry(ZipEntry("lib/$abi/${library.name}"))
                    library.inputStream().use { it.transferTo(out) }
                    out.closeEntry()
                }
            }
        }
    }
}

val aligned = layout.buildDirectory.file("game/aligned.apk")
val signed = layout.buildDirectory.file("outputs/rusted-warfare-libgdx-debug.apk")
val key = layout.buildDirectory.file("signing/debug.keystore")
tasks.register<Exec>("alignApk") {
    dependsOn("assembleUnsigned")
    inputs.file(unsigned)
    outputs.file(aligned)
    doFirst {
        val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
        commandLine(File(toolsDir.get(), "zipalign$suffix"), "-f", "4", unsigned.get().asFile, aligned.get().asFile)
    }
}
tasks.register<Exec>("debugKey") {
    outputs.file(key)
    onlyIf { !key.get().asFile.exists() }
    doFirst {
        key.get().asFile.parentFile.mkdirs()
        val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
        commandLine(File(System.getProperty("java.home"), "bin/keytool$suffix"), "-genkeypair", "-keystore", key.get().asFile,
            "-storepass", "android", "-keypass", "android", "-alias", "androiddebugkey", "-keyalg", "RSA",
            "-keysize", "2048", "-validity", "10000", "-dname", "CN=Android Debug,O=Android,C=US")
    }
}
tasks.register<JavaExec>("signDebug") {
    dependsOn("alignApk", "debugKey")
    classpath = files(toolsDir.map { File(it, "lib/apksigner.jar") })
    mainClass = "com.android.apksigner.ApkSignerTool"
    inputs.files(aligned, key)
    outputs.file(signed)
    doFirst {
        signed.get().asFile.parentFile.mkdirs()
        args("sign", "--ks", key.get().asFile.absolutePath, "--ks-pass", "pass:android",
            "--out", signed.get().asFile.absolutePath, aligned.get().asFile.absolutePath)
    }
}
tasks.register<JavaExec>("bundleDebug") {
    dependsOn("signDebug")
    classpath = files(toolsDir.map { File(it, "lib/apksigner.jar") })
    mainClass = "com.android.apksigner.ApkSignerTool"
    doFirst { args("verify", "--verbose", signed.get().asFile.absolutePath) }
}
