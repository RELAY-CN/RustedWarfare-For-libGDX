import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins { kotlin("jvm") }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

val originalPath = providers.gradleProperty("originalDir")
val originalDir = file(originalPath.getOrElse("libs/1.15"))
val moduleCache = rootProject.layout.projectDirectory.dir(".cache/Desktop-LwJGL3")
val jreArchive = providers.gradleProperty("jreArchive").map { rootProject.file(it) }
    .getOrElse(moduleCache.file("jre/temurin-17.0.21.1+2.zip").asFile)
val jreSha256 = "739d8f2fd286dc2736d55cc8c9260980baefd275ad48cda242335bb0f08e0795"
val jreUrl = "https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/" +
    "OpenJDK17U-jre_x64_windows_hotspot_17.0.21.1_2.zip"
val jreDirectory = layout.buildDirectory.dir("java17")
val java17 = jreDirectory.map { it.file("jdk-17.0.21.1+2-jre/bin/java.exe").asFile }

fun checkJreArchive(archive: File) {
    val digest = MessageDigest.getInstance("SHA-256")
    archive.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            digest.update(buffer, 0, count)
        }
    }
    val actual = HexFormat.of().formatHex(digest.digest())
    if (actual != jreSha256) throw GradleException("Java 17 archive SHA-256 mismatch: $actual")
}

tasks.register("verifyJava17Archive") {
    doLast {
        if (jreArchive.isFile) {
            checkJreArchive(jreArchive)
        } else {
            if (providers.gradleProperty("jreArchive").isPresent || gradle.startParameter.isOffline) {
                throw GradleException("Missing Java 17 archive; supply -PjreArchive=<zip>: $jreArchive")
            }
            jreArchive.parentFile.mkdirs()
            val temporary = Files.createTempFile(jreArchive.parentFile.toPath(), "temurin-", ".download")
            try {
                // 校验通过后再移入缓存，下载中断时仍可重试。
                val download = ProcessBuilder("curl", "--fail", "--location", "--show-error", "--silent",
                    "--connect-timeout", "30", "--speed-limit", "1024", "--speed-time", "60", "--retry", "2",
                    "--max-time", "1800", "--output", temporary.toString(), jreUrl).inheritIO().start()
                try {
                    if (download.waitFor() != 0) {
                        throw GradleException("JRE download failed: curl exit ${download.exitValue()}; use -PjreArchive")
                    }
                } finally {
                    if (download.isAlive) download.destroyForcibly()
                }
                checkJreArchive(temporary.toFile())
                Files.move(temporary, jreArchive.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }
}
tasks.register<Sync>("prepareJava17") {
    dependsOn("verifyJava17Archive")
    from(provider { zipTree(jreArchive) })
    into(jreDirectory)
    doLast {
        if (!java17.get().isFile) throw GradleException("Java 17 archive has no expected executable")
    }
}

val mainSource = sourceSets.main.get()
val bootstrapSource = sourceSets.create("bootstrap") { java.srcDir("src/bootstrap/java") }
val portableTestSource = sourceSets.create("portableTest") {
    kotlin.srcDirs("src/main/kotlin", "src/patcher/kotlin", "src/test/kotlin", "src/portableTest/kotlin")
    kotlin.include("**/AL.kt", "**/FramePacer.kt", "**/Keyboard.kt", "**/LegacyGL.kt", "**/LWJGLException.kt",
        "**/NativeException.kt", "**/WindowsIme.kt", "**/WeakResourceList.kt", "**/LegacyBindings.kt",
        "**/OffscreenBindings.kt", "**/LinkageAudit.kt", "**/PlatformNatives.kt", "**/KeyboardTest.kt",
        "**/WeakResourceListTest.kt", "**/PlatformNativesTest.kt", "**/FramePacerTest.kt")
}
val patcherSource = sourceSets.create("patcher") {
    java.srcDir("src/patcher/java")
    // 补丁编译与注解解析需要原版类型；这些编译依赖不会打入运行包。
    compileClasspath += mainSource.output + mainSource.compileClasspath
    runtimeClasspath += mainSource.output + mainSource.compileClasspath
}
val bundled by configurations.creating
configurations.implementation { extendsFrom(bundled) }

val lwjglModules = listOf("lwjgl", "lwjgl-glfw", "lwjgl-opengl", "lwjgl-openal", "lwjgl-stb")
val targets = mapOf("windows-x64" to "natives-windows", "windows-x86" to "natives-windows-x86",
    "linux-x64" to "natives-linux")
val platformLibraries = targets.mapValues { (target, classifier) ->
    val libraries = configurations.create(target.replace("-", "") + "Natives")
    lwjglModules.forEach { module ->
        dependencies.add(libraries.name, "org.lwjgl:$module:3.4.3:$classifier") {
            this as ExternalModuleDependency
            isTransitive = false
        }
    }
    libraries
}
val testTarget = (if (System.getProperty("os.name").startsWith("Windows")) "windows-" else "linux-") +
    (if (System.getProperty("sun.arch.data.model") == "32") "x86" else "x64")
if (testTarget !in targets) throw GradleException("No native test libraries for $testTarget")
configurations.testRuntimeOnly { extendsFrom(platformLibraries.getValue(testTarget)) }
configurations[portableTestSource.implementationConfigurationName].extendsFrom(
    configurations[patcherSource.implementationConfigurationName], configurations.testImplementation.get())
configurations[portableTestSource.runtimeOnlyConfigurationName].extendsFrom(configurations.testRuntimeOnly.get())

dependencies {
    bundled(BuildDependencies.framework(project, "API-Desktop-Hook"))
    add(patcherSource.implementationConfigurationName, BuildDependencies.framework(project, "API-Desktop-Tools"))
    // ASM 是 Tools 的 implementation 依赖；注解编译复用其运行 classpath，不把工具打入游戏包。
    compileOnly(files(configurations[patcherSource.runtimeClasspathConfigurationName]))
    bundled("org.jetbrains.kotlin:kotlin-stdlib:2.4.21")
    bundled("org.jspecify:jspecify:1.0.0")
    lwjglModules.forEach { bundled("org.lwjgl:$it:3.4.3") }
    bundled("net.java.dev.jna:jna:5.18.1")
    compileOnly(files(File(originalDir, "game-lib.jar"), fileTree(File(originalDir, "libs")) {
        include("*.jar")
        exclude("lwjgl*.jar", "natives-*.jar", "jinput.jar", "android.jar")
    }))
    add(patcherSource.implementationConfigurationName, "org.ow2.asm:asm-commons:9.11.1")
    add(patcherSource.implementationConfigurationName, "org.ow2.asm:asm-util:9.11.1")
    testImplementation("org.junit.jupiter:junit-jupiter:5.14.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = if (name == "compileBootstrapJava") 8 else 17
}
tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget = if (name == "compileBootstrapKotlin") JvmTarget.JVM_1_8 else JvmTarget.JVM_17
        freeCompilerArgs.add(if (name == "compileBootstrapKotlin") "-Xjdk-release=8" else "-Xjdk-release=17")
    }
}
tasks.test {
    useJUnitPlatform()
    if (System.getProperty("os.name").startsWith("Windows")) {
        dependsOn("prepareJava17")
        setExecutable(java17.get().absolutePath)
    }
}
val portableCheck by tasks.registering(Test::class) {
    dependsOn(bootstrapSource.classesTaskName, portableTestSource.classesTaskName)
    testClassesDirs = portableTestSource.output.classesDirs
    classpath = portableTestSource.runtimeClasspath
    useJUnitPlatform()
}
tasks.check { dependsOn(portableCheck) }

val runtimeJar = layout.buildDirectory.file("runtime/game-runtime.jar")
fun Jar.configureGameJar(payload: Provider<RegularFile>, target: String) {
    dependsOn(bootstrapSource.classesTaskName)
    destinationDirectory = layout.buildDirectory.dir("dist")
    from(bootstrapSource.output)
    from(payload) { into("runtime") }
    manifest { attributes("Main-Class" to "kim.der.relaycn.rwforlwjglc.bootstrap.Launcher", "RW-Target" to target) }
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
val buildAll by tasks.registering {
    group = "build"
    description = "Build game bundles for Windows x64, Windows x86 and Linux x64."
}
targets.keys.forEach { target ->
    val suffix = target.split('-').joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
    val primary = target == "windows-x64"
    val payload = if (primary) runtimeJar else layout.buildDirectory.file("runtime/$target/game-runtime.jar")
    val nativeDir = file(providers.gradleProperty("nativeDir$suffix").orElse(originalPath)
        .getOrElse("libs/natives/$target"))
    val patch = tasks.register<JavaExec>(if (primary) "patchGame" else "patchGame$suffix") {
        dependsOn(tasks.classes, patcherSource.classesTaskName)
        classpath = patcherSource.runtimeClasspath
        mainClass = "kim.der.relaycn.rwforlwjglc.patch.GamePatcher"
        inputs.property("target", target)
        inputs.files(File(originalDir, "game-lib.jar"), fileTree(File(originalDir, "libs")) { include("*.jar") })
        inputs.files(fileTree(nativeDir) { include("*.dll", "*.so", "*.so.*") }, platformLibraries.getValue(target))
        inputs.files(bundled, mainSource.output, patcherSource.output)
        outputs.file(payload)
        outputs.file(payload.map { File(it.asFile.parentFile, "patches.txt") })
        doFirst {
            args = listOf(originalDir.absolutePath, payload.get().asFile.absolutePath, mainSource.output.asPath,
                target, nativeDir.absolutePath) +
                (bundled.files + platformLibraries.getValue(target).files).map { it.absolutePath }
        }
    }
    val audits = mapOf("verifyLinkage" to "LinkageAudit", "verifySystemBytecode" to "BytecodeAudit").map { (name, audit) ->
        tasks.register<JavaExec>(if (primary) name else name + suffix) {
            dependsOn(patch)
            classpath = patcherSource.runtimeClasspath
            mainClass = "kim.der.relaycn.rwforlwjglc.patch.$audit"
            args(payload.get().asFile.absolutePath)
            if (audit == "BytecodeAudit") jvmArgs("-Xverify:all")
        }
    }
    val bundle = tasks.register<Jar>(if (primary) "bundleSystemJava" else "bundle$suffix") {
        dependsOn(audits)
        configureGameJar(payload, target)
        archiveFileName = if (primary) "game-lib-system-java.jar" else "game-lib-$target.jar"
    }
    buildAll.configure { dependsOn(bundle) }
}
val bundleGame by tasks.registering(Jar::class) {
    configureGameJar(runtimeJar, "windows-x64")
    dependsOn("prepareJava17", "verifyLinkage", "verifyBytecode", tasks.test)
    archiveFileName = "game-lib.jar"
    from(jreArchive) { into("runtime"); rename { "java17.zip" } }
    manifest { attributes("RW-JRE-SHA256" to jreSha256) }
}
buildAll.configure { dependsOn(bundleGame) }
tasks.jar {
    archiveFileName = "adapter.jar"
    destinationDirectory = layout.buildDirectory.dir("intermediates")
}
tasks.assemble { dependsOn(bundleGame, "bundleSystemJava") }
tasks.register<JavaExec>("verifyBytecode") {
    dependsOn("patchGame")
    if (System.getProperty("os.name").startsWith("Windows")) {
        dependsOn("prepareJava17")
        setExecutable(java17.get().absolutePath)
    }
    classpath = patcherSource.runtimeClasspath
    mainClass = "kim.der.relaycn.rwforlwjglc.patch.BytecodeAudit"
    args(runtimeJar.get().asFile.absolutePath)
    jvmArgs("-Xverify:all")
}

val nativeTestSuffix = testTarget.split('-').joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
val nativeTestPatch = if (testTarget == "windows-x64") "patchGame" else "patchGame$nativeTestSuffix"
val nativeTestJar = if (testTarget == "windows-x64") runtimeJar else
    layout.buildDirectory.file("runtime/$testTarget/game-runtime.jar")
val nativeTestSource = sourceSets.create("nativeTest") {
    compileClasspath = files(nativeTestJar).builtBy(tasks.named(nativeTestPatch))
    runtimeClasspath = output + files(nativeTestJar)
}
tasks.register<JavaExec>("nativeSmoke") {
    dependsOn(nativeTestPatch, nativeTestSource.classesTaskName)
    if (testTarget == "windows-x64") {
        dependsOn("prepareJava17")
        setExecutable(java17.get().absolutePath)
    }
    classpath = nativeTestSource.runtimeClasspath
    mainClass = "kim.der.relaycn.rwforlwjglc.verify.NativeSmoke"
    providers.gradleProperty("testOpenGL").orNull?.let { systemProperty("rw.openglLibrary", file(it).absolutePath) }
    if (providers.gradleProperty("testNullAudio").getOrElse("false") == "true") environment("ALSOFT_DRIVERS", "null")
}

tasks.register("copyTestGame") {
    dependsOn(bundleGame)
    doLast {
        val gameDir = file(originalPath.getOrElse("${System.getProperty("user.home")}/Downloads/Rusted Warfare"))
        val destination = moduleCache.dir("test-game").asFile
        if (!File(gameDir, "assets/gui/mainMenu.rml").isFile) {
            throw GradleException("copyTestGame 需要完整游戏目录，请用 -PoriginalDir 指定")
        }
        if (destination.canonicalFile.toPath().startsWith(gameDir.canonicalFile.toPath())) {
            throw GradleException("测试目录不能位于原版目录内")
        }
        copy {
            from(gameDir)
            into(destination)
            exclude("game-lib.jar", "jvm/**", "jvm64/**", "jvm_17/**", "cache/**", "replays/**", "saves/**", "lastrun.log")
        }
        copy { from(bundleGame.get().archiveFile); into(destination) }
    }
}
