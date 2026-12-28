import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { kotlin("jvm") }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin.compilerOptions.jvmTarget = JvmTarget.JVM_17
val gdxVersion = BuildDependencies.GDX_VERSION
val original = providers.gradleProperty("originalDir")
val gameTools by configurations.creating
dependencies {
    implementation(project(":Core"))
    implementation(BuildDependencies.framework(project, "API-Desktop-Hook"))
    implementation("com.badlogicgames.gdx:gdx-backend-lwjgl3:$gdxVersion")
    runtimeOnly("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-desktop")
    runtimeOnly("com.badlogicgames.gdx:gdx-freetype-platform:$gdxVersion:natives-desktop")
    compileOnly(files(original.map { File(it, "game-lib.jar") }))
    compileOnly(files(original.map { File(it, "libs/android.jar") }))
    compileOnly(files(original.map { File(it, "libs/android-platform-lib.jar") }))
    gameTools(BuildDependencies.framework(project, "API-Desktop-Tools"))
}

val mainSource = sourceSets.main.get()
val lifecycleTestClasses = layout.buildDirectory.dir("lifecycle-test")
val compileLifecycleTest by tasks.registering(JavaCompile::class) {
    dependsOn(tasks.classes)
    source(fileTree("tools-test") { include("*.java") })
    classpath = mainSource.output + configurations.compileClasspath.get()
    destinationDirectory = lifecycleTestClasses
    // 测试用 Class-File API 生成原版混淆类的替身；生产包仍面向 Java 17。
    options.release = 25
    sourceCompatibility = "25"
    targetCompatibility = "25"
    options.encoding = "UTF-8"
}
val lifecycleTest by tasks.registering(JavaExec::class) {
    dependsOn(compileLifecycleTest)
    classpath = files(lifecycleTestClasses) + mainSource.output +
        configurations.runtimeClasspath.get() + configurations.compileClasspath.get()
    mainClass = "DesktopLifecycleTest"
}
val pluginPickerTest by tasks.registering(JavaExec::class) {
    dependsOn(compileLifecycleTest)
    classpath = files(lifecycleTestClasses) + mainSource.output + configurations.compileClasspath.get()
    mainClass = "DesktopPluginPickerTest"
}
val gameContentTest by tasks.registering(JavaExec::class) {
    dependsOn(compileLifecycleTest)
    classpath = files(lifecycleTestClasses) + mainSource.output + configurations.compileClasspath.get()
    mainClass = "DesktopGameContentFilesTest"
}
val bundledPluginsTest by tasks.registering(JavaExec::class) {
    dependsOn(compileLifecycleTest)
    classpath = files(lifecycleTestClasses) + mainSource.output + configurations.compileClasspath.get()
    mainClass = "DesktopBundledPluginsTest"
}
tasks.check { dependsOn(lifecycleTest, pluginPickerTest, gameContentTest, bundledPluginsTest) }

tasks.register<JavaExec>("bundleGame") {
    dependsOn(tasks.jar)
    mainClass = "kim.der.relaycn.rwframework.patch.HostedGameCli"
    classpath = gameTools
    val gameJar = layout.buildDirectory.file("dist/game-lib.jar")
    inputs.dir(original.map { File(it, "libs") })
    inputs.file(original.map { File(it, "game-lib.jar") })
    inputs.files(configurations.runtimeClasspath, tasks.jar.flatMap { it.archiveFile })
    inputs.file(rootProject.file("scripts/PatchDesktopBackend.java"))
    outputs.file(gameJar)
    doFirst {
        args = listOf(file(original.get()).absolutePath, gameJar.get().asFile.absolutePath,
            "kim.der.relaycn.rwgdx.host.DesktopLauncher", tasks.jar.get().archiveFile.get().asFile.absolutePath) +
            configurations.runtimeClasspath.get().files.map { it.absolutePath }
    }
    doLast {
        val result = providers.exec {
            commandLine(File(System.getProperty("java.home"), "bin/java"),
                rootProject.file("scripts/PatchDesktopBackend.java"), gameJar.get().asFile)
            isIgnoreExitValue = true
        }
        print(result.standardOutput.asText.get())
        System.err.print(result.standardError.asText.get())
        result.result.get().assertNormalExitValue()
    }
}

// 从通用桌面包派生单平台包，保留宿主入口和原有许可证。
val desktopBundle = layout.buildDirectory.file("dist/game-lib.jar")
tasks.register<Zip>("bundleWindowsX64") {
    dependsOn("bundleGame")
    destinationDirectory.set(layout.buildDirectory.dir("dist"))
    archiveFileName.set("game-lib-windows-x64.jar")
    from(zipTree(desktopBundle)) {
        exclude("linux/**", "macos/**", "windows/x86/**")
        exclude("META-INF/linux/**", "META-INF/macos/**", "META-INF/windows/x86/**")
        exclude("libgdx*.so", "libgdx*.dylib", "gdx.dll", "gdx-freetype.dll")
    }
}
