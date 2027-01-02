import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.*
import java.io.File
import java.util.Properties
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** 仅把插件实现作为 D8 program input，宿主和 Framework 留在父加载器。 */
class UiPluginPackaging : Plugin<Project> {
    /** 注册桌面发行 JAR 和独立 Android 插件 APK 的编译、对齐与签名任务。 */
    override fun apply(project: Project) = with(project) {
        val desktopJar = tasks.named<Jar>("jar")
        tasks.register("bundleDesktop") { dependsOn(desktopJar) }
        // libRocket 桌面端依赖原版 com.LibRocket 和 rocketConnector，其类和动态库不能进入 Android 包。
        val sources = extensions.getByType<SourceSetContainer>()
        val android = if (name == "libRocket") sources.create("android") else sources.getByName("main")
        val pluginJar = if (name == "libRocket") {
            val bridge = project(":RmlUi")
            dependencies.add(android.compileOnlyConfigurationName, project(":Core"))
            dependencies.add(android.compileOnlyConfigurationName, bridge)
            tasks.register<Jar>("androidJar") {
                archiveClassifier.set("android")
                from(android.output, bridge.extensions.getByType<SourceSetContainer>().getByName("main").output)
            }
        } else desktopJar
        val compilerTools = androidCompilerTools()
        val uiId = mapOf("libRocket" to "librocket", "RmlUi-libRocket" to "rmlui",
            "MaterialDesign" to "material", "HumanInterfaceGuidelines" to "hig", "FluentDesign" to "fluent").getValue(name)
        val applicationId = "kim.der.relaycn.rwgdx.plugin.$uiId"
        // 桌面启动器与插件列表显示的应用名；不能在任务闭包内读取 name，那里指向任务名。
        val pluginTitle = mapOf("librocket" to "RW 界面 · libRocket", "rmlui" to "RW 界面 · RmlUi",
            "material" to "RW 界面 · Material Design",
            "hig" to "RW 界面 · Human Interface", "fluent" to "RW 界面 · Fluent Design").getValue(uiId)
        val sdk = providers.gradleProperty("androidSdk").orElse(providers.environmentVariable("ANDROID_HOME"))
        val androidJar = sdk.map { File(it, "platforms/android-35/android.jar") }
        val toolsDir = sdk.map { File(it, "build-tools/${providers.gradleProperty("androidBuildTools").getOrElse("35.0.0")}") }
        val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
        val shared = project(":Plugin-Android").file("src/main")
        val configurationJar = project(":Plugin-Android").tasks.named<Jar>("jar")
        val manifest = layout.buildDirectory.file("plugin/AndroidManifest.xml")
        val generateManifest = tasks.register("generatePluginManifest") {
            inputs.property("uiId", uiId)
            inputs.property("title", pluginTitle)
            outputs.file(manifest)
            doLast {
                manifest.get().asFile.apply { parentFile.mkdirs() }.writeText("""
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$applicationId" android:versionCode="1" android:versionName="1.0">
                      <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="35" />
                      <application android:label="$pluginTitle" android:theme="@style/PluginTheme" android:allowBackup="false" android:extractNativeLibs="true">
                        <meta-data android:name="rw.ui" android:value="$uiId" />
                        <activity android:name="kim.der.relaycn.rwgdx.pluginconfig.PluginConfigurationActivity" android:exported="true">
                          <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
                          <intent-filter><action android:name="kim.der.relaycn.rwframework.CONFIGURE_PLUGIN" /><category android:name="android.intent.category.DEFAULT" /></intent-filter>
                        </activity>
                      </application>
                    </manifest>
                """.trimIndent())
            }
        }
        val compiledResources = layout.buildDirectory.file("plugin/resources.zip")
        val compileResources = tasks.register<Exec>("compilePluginResources") {
            inputs.dir(File(shared, "res"))
            outputs.file(compiledResources)
            doFirst {
                compiledResources.get().asFile.parentFile.mkdirs()
                commandLine(File(toolsDir.get(), "aapt2$suffix"), "compile", "--dir", File(shared, "res"), "-o", compiledResources.get().asFile)
            }
        }
        val resources = layout.buildDirectory.file("plugin/resources.apk")
        val linkResources = tasks.register<Exec>("linkPluginResources") {
            dependsOn(generateManifest, compileResources)
            inputs.files(manifest, compiledResources, androidJar)
            outputs.file(resources)
            doFirst { commandLine(File(toolsDir.get(), "aapt2$suffix"), "link", "-I", androidJar.get(),
                "--manifest", manifest.get().asFile, "--min-sdk-version", "21", "--target-sdk-version", "35",
                "-o", resources.get().asFile, compiledResources.get().asFile) }
        }
        val dex = layout.buildDirectory.dir("plugin/dex")
        val dexPlugin = tasks.register<JavaExec>("dexPlugin") {
            dependsOn(pluginJar, configurationJar)
            val hostClasspath = configurations.named(android.compileClasspathConfigurationName)
            inputs.files(pluginJar.flatMap { it.archiveFile }, configurationJar.flatMap { it.archiveFile }, hostClasspath, androidJar)
            outputs.dir(dex)
            mainClass.set("com.android.tools.r8.D8")
            classpath = compilerTools
            doFirst {
                delete(dex)
                dex.get().asFile.mkdirs()
                args = listOf("--release", "--min-api", "21", "--lib", androidJar.get().absolutePath,
                    "--output", dex.get().asFile.absolutePath) + hostClasspath.get().files.filter { it.exists() }.flatMap { listOf("--classpath", it.absolutePath) } +
                    listOf(pluginJar.get().archiveFile.get().asFile.absolutePath, configurationJar.get().archiveFile.get().asFile.absolutePath)
            }
        }
        val nativeLibraries = when (uiId) {
            "rmlui" -> registerAndroidLibraries(project(":RmlUi"), "rw_rmlui", "rmluiSourceDir", "RMLUI_SOURCE_DIR")
            "librocket" -> registerAndroidLibraries(project, "rw_librocket", "libRocketSourceDir", "FETCHCONTENT_SOURCE_DIR_LIBROCKET")
            else -> emptyMap()
        }
        val unsigned = layout.buildDirectory.file("plugin/unsigned.apk")
        tasks.register("assembleUnsigned") {
            dependsOn(dexPlugin, linkResources)
            inputs.files(pluginJar.flatMap { it.archiveFile }, dex, resources, nativeLibraries.values)
            outputs.file(unsigned)
            doLast {
                ZipOutputStream(unsigned.get().asFile.outputStream()).use { out ->
                    fun add(path: String, bytes: ByteArray, stored: Boolean = false) {
                        val entry = ZipEntry(path)
                        if (stored) { entry.method = ZipEntry.STORED; entry.size = bytes.size.toLong(); entry.crc = CRC32().apply { update(bytes) }.value }
                        out.putNextEntry(entry); out.write(bytes); out.closeEntry()
                    }
                    ZipFile(resources.get().asFile).use { zip -> zip.entries().asSequence().filter { !it.isDirectory }.forEach {
                        add(it.name, zip.getInputStream(it).use { stream -> stream.readBytes() }, it.name == "resources.arsc")
                    } }
                    dex.get().asFile.listFiles()!!.filter { it.extension == "dex" }.sorted().forEach { add(it.name, it.readBytes()) }
                    ZipFile(pluginJar.get().archiveFile.get().asFile).use { zip ->
                        // .kotlin_module 只供编译器解析顶层声明，运行时不需要。
                        val entries = zip.entries().asSequence().filter { !it.isDirectory && !it.name.endsWith(".class") &&
                            !it.name.endsWith(".kotlin_module") && it.name != "META-INF/MANIFEST.MF" }.toList()
                        check(entries.count { it.name.startsWith("META-INF/rw-plugins/") && it.name.endsWith(".properties") } == 1) { "Each APK must declare exactly one plugin" }
                        val declaration = entries.single { it.name.startsWith("META-INF/rw-plugins/") && it.name.endsWith(".properties") }
                        val metadata = Properties().apply { zip.getInputStream(declaration).use { load(it) } }
                        check(metadata.getProperty("uiIds").split(',').map { it.trim() }.contains(uiId)) { "Configuration UI ID is not declared by the plugin: $uiId" }
                        entries.forEach { add(it.name, zip.getInputStream(it).use { stream -> stream.readBytes() }) }
                    }
                    nativeLibraries.forEach { (abi, libraries) -> libraries.files.forEach { add("lib/$abi/${it.name}", it.readBytes()) } }
                }
            }
        }
        val aligned = layout.buildDirectory.file("outputs/$name-unsigned.apk")
        tasks.register<Exec>("alignApk") {
            dependsOn("assembleUnsigned")
            inputs.file(unsigned); outputs.file(aligned)
            doFirst {
                aligned.get().asFile.parentFile.mkdirs()
                commandLine(File(toolsDir.get(), "zipalign$suffix"), "-f", "-P", "16", "4", unsigned.get().asFile, aligned.get().asFile)
            }
        }
        registerReleaseSigning(aligned, toolsDir, name)
    }
}

private fun Project.registerAndroidLibraries(
    module: Project,
    target: String,
    sourceProperty: String,
    sourceOption: String,
): Map<String, org.gradle.api.file.ConfigurableFileCollection> {
    val sdk = providers.gradleProperty("androidSdk").orElse(providers.environmentVariable("ANDROID_HOME"))
    val ndk = providers.gradleProperty("androidNdk").orElse(providers.environmentVariable("ANDROID_NDK_HOME"))
        .orElse(sdk.map { File(it, "ndk/28.2.13676358").path })
    val cmake = providers.gradleProperty("cmakeExecutable").orElse("cmake")
    val source = module.file("Native")
    val sourceDir = providers.gradleProperty(sourceProperty).orElse("")
    val library = module.name.replaceFirstChar { it.uppercase() }
    return listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64").associateWith { abi ->
        val buildDir = module.layout.buildDirectory.dir("android/$abi").get().asFile
        val taskSuffix = abi.replace(Regex("[^A-Za-z0-9]"), "_")
        val configure = tasks.register<Exec>("configure${library}_$taskSuffix") {
            inputs.file(File(source, "CMakeLists.txt"))
            inputs.property("ndk", ndk); inputs.property("cmake", cmake)
            inputs.property("ninja", providers.gradleProperty("ninjaExecutable").orElse(""))
            inputs.property(sourceProperty, sourceDir)
            inputs.property("freetypeSourceDir", providers.gradleProperty("freetypeSourceDir").orElse(""))
            outputs.file(File(buildDir, "CMakeCache.txt"))
            doFirst {
                commandLine(cmake.get(), "-S", source, "-B", buildDir, "-G", "Ninja",
                    "-DCMAKE_TOOLCHAIN_FILE=${File(ndk.get(), "build/cmake/android.toolchain.cmake")}",
                    "-DANDROID_ABI=$abi", "-DANDROID_PLATFORM=android-21", "-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=Release",
                    "-D$sourceOption=${sourceDir.get()}",
                    "-DFETCHCONTENT_SOURCE_DIR_FREETYPE=${providers.gradleProperty("freetypeSourceDir").getOrElse("")}")
                providers.gradleProperty("ninjaExecutable").orNull?.let { args("-DCMAKE_MAKE_PROGRAM=$it") }
            }
        }
        val build = tasks.register<Exec>("build${library}_$taskSuffix") {
            dependsOn(configure)
            commandLine(cmake.get(), "--build", buildDir, "--target", target, "--parallel", "4")
        }
        files(File(buildDir, "lib$target.so")).builtBy(build)
    }
}
