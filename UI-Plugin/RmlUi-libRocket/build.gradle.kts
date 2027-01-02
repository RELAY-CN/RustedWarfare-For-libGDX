plugins { `java-library` }

dependencies {
    compileOnly(project(":Core"))
    implementation(project(":RmlUi"))
    testImplementation(project(":Core"))
}

val rmlLibrary = project(":RmlUi")
evaluationDependsOn(rmlLibrary.path)
tasks.jar {
    dependsOn(rmlLibrary.tasks.named("classes"))
    from(rmlLibrary.extensions.getByType<SourceSetContainer>().named("main").get().output)
}

val desktopPlatform: String by rmlLibrary.extra
val desktopNative: Provider<RegularFile> by rmlLibrary.extra
val desktopPluginJar by tasks.registering(Jar::class) {
    dependsOn(tasks.jar, rmlLibrary.tasks.named("buildNative"))
    archiveFileName.set("RmlUi-libRocket_$desktopPlatform.jar")
    destinationDirectory.set(layout.buildDirectory.dir("desktop"))
    from(tasks.jar.map { zipTree(it.archiveFile) })
    from(desktopNative) { into("META-INF/natives/$desktopPlatform") }
}
tasks.named("bundleDesktop") { dependsOn(desktopPluginJar) }

val nativeSmokeFiles by tasks.registering(Sync::class) {
    dependsOn(desktopPluginJar)
    into(layout.buildDirectory.dir("native-smoke"))
    from(desktopPluginJar.flatMap { it.archiveFile }, configurations.runtimeClasspath, configurations.compileClasspath)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
tasks.register<Exec>("verifyDesktopNative") {
    dependsOn(nativeSmokeFiles)
    doFirst {
        val javaHome = providers.gradleProperty("nativeSmokeJavaHome").getOrElse(System.getProperty("java.home"))
        commandLine(File(javaHome, "bin/java"), "--class-path",
            fileTree(layout.buildDirectory.dir("native-smoke")) { include("*.jar") }.asPath,
            rootProject.file("scripts/RmlNativeSmoke.java"))
    }
}

tasks.named<Test>("test") { failOnNoDiscoveredTests = false }

val original = providers.gradleProperty("originalDir").orElse("${System.getProperty("user.home")}/Downloads/Rusted Warfare")
val verifyOriginalScripts = tasks.register<JavaExec>("verifyOriginalScripts") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "kim.der.relaycn.rwgdx.originalrml.OriginalRmlScriptsCheckKt"
    args(rootProject.file(original.get()))
}
tasks.named("check") { dependsOn(verifyOriginalScripts) }

// 完整原版目录提供字体、地图和缩略图，独立 JNI 矩阵只需原生库。
tasks.register<JavaExec>("verifyOriginalNative") {
    dependsOn(tasks.testClasses, desktopPluginJar)
    classpath = sourceSets.test.get().runtimeClasspath + files(desktopPluginJar)
    mainClass = "kim.der.relaycn.rwgdx.originalrml.OriginalNativeCheck"
    args(rootProject.file(original.get()))
}

// 在桌面进程加载与 APK 同源码的 libRocket 桥，复用移动菜单的命中和生命周期检查。
tasks.register<JavaExec>("verifyMobileRocket") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "kim.der.relaycn.rwgdx.originalrml.OriginalNativeCheck"
    args(rootProject.file(original.get()), "--librocket")
    val library = providers.gradleProperty("mobileRocketLibrary")
    doFirst { systemProperty("rw.rmlui.library", rootProject.file(library.get()).absolutePath) }
}
