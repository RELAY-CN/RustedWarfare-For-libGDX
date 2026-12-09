plugins { `java-library` }

dependencies { compileOnly(project(":Core")) }

val cmake = providers.gradleProperty("cmakeExecutable").orElse("cmake")
val windows = System.getProperty("os.name").startsWith("Windows")
val macos = System.getProperty("os.name").startsWith("Mac")
val architecture = providers.gradleProperty("rmluiArchitecture").getOrElse(when (System.getProperty("os.arch")) {
    "amd64", "x86_64" -> "x64"
    "aarch64", "arm64" -> "arm64"
    "arm", "armv7l" -> "arm"
    "x86", "i386", "i686" -> "x86"
    else -> error("Unsupported RmlUi build architecture: ${System.getProperty("os.arch")}")
})
val platform = "${if (windows) "win" else if (macos) "macos" else "linux"}-$architecture"
check(platform in setOf("win-x86", "win-x64", "linux-x64", "linux-arm", "linux-arm64", "macos-x64", "macos-arm64")) {
    "Unsupported RmlUi desktop target: $platform"
}
val nativeBuild = layout.buildDirectory.dir("native/$platform")
val desktopPlatform by extra(platform)
val desktopNative by extra(nativeBuild.map {
    it.file(if (windows) "Release/rw_rmlui.dll" else if (macos) "librw_rmlui.dylib" else "librw_rmlui.so")
})
val configureNative by tasks.registering(Exec::class) {
    inputs.dir("Native")
    inputs.property("platform", platform)
    inputs.property("cmakeArgs", providers.gradleProperty("nativeCmakeArgs").orElse(""))
    inputs.property("rmluiSourceDir", providers.gradleProperty("rmluiSourceDir").orElse(""))
    inputs.property("freetypeSourceDir", providers.gradleProperty("freetypeSourceDir").orElse(""))
    inputs.property("nativeJdkHome", providers.gradleProperty("nativeJdkHome").orElse(System.getProperty("java.home")))
    outputs.file(nativeBuild.map { it.file("CMakeCache.txt") })
    commandLine(cmake.get(), "--fresh", "-S", file("Native"), "-B", nativeBuild.get().asFile, "-DCMAKE_BUILD_TYPE=Release")
    doFirst {
        // Windows 位数由 MSVC 开发环境确定，避免把 -A 传给 Ninja/NMake。
        if (windows) args("-G", "Ninja Multi-Config")
        providers.gradleProperty("ninjaExecutable").orNull?.let { args("-DCMAKE_MAKE_PROGRAM=$it") }
        providers.gradleProperty("rmluiSourceDir").orNull?.let { args("-DRMLUI_SOURCE_DIR=$it") }
        providers.gradleProperty("freetypeSourceDir").orNull?.let { args("-DFETCHCONTENT_SOURCE_DIR_FREETYPE=$it") }
        // x86 Windows 必须使用仍定义 __stdcall 的匹配 JNI 头文件。
        args("-DJAVA_HOME=" + providers.gradleProperty("nativeJdkHome").getOrElse(System.getProperty("java.home")).replace(File.separatorChar, '/'))
        providers.gradleProperty("nativeCmakeArgs").orNull?.split(';')?.let { args(it) }
    }
}
tasks.register<Exec>("buildNative") {
    dependsOn(configureNative)
    inputs.dir("Native")
    outputs.dir(nativeBuild)
    commandLine(cmake.get(), "--build", nativeBuild.get().asFile, "--config", "Release", "--parallel", "4")
}
