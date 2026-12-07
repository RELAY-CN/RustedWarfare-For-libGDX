plugins { `java-library` }

dependencies { compileOnly(project(":Core")) }

val nativeBuild = layout.buildDirectory.dir("native")
val cmake = providers.gradleProperty("cmakeExecutable").orElse("cmake")
val windows = System.getProperty("os.name").startsWith("Windows")
val desktopPlatform by extra(if (windows) "win-x64" else "linux-x64")
val desktopNative by extra(nativeBuild.map { it.file(if (windows) "Release/rw_rmlui.dll" else "librw_rmlui.so") })
val configureNative by tasks.registering(Exec::class) {
    inputs.dir("Native")
    outputs.file(nativeBuild.map { it.file("CMakeCache.txt") })
    commandLine(cmake.get(), "-S", file("Native"), "-B", nativeBuild.get().asFile, "-DCMAKE_BUILD_TYPE=Release")
    doFirst {
        providers.gradleProperty("rmluiSourceDir").orNull?.let { args("-DRMLUI_SOURCE_DIR=$it") }
        providers.gradleProperty("nativeCmakeArgs").orNull?.split(';')?.let { args(it) }
    }
}
tasks.register<Exec>("buildNative") {
    dependsOn(configureNative)
    inputs.dir("Native")
    outputs.dir(nativeBuild)
    commandLine(cmake.get(), "--build", nativeBuild.get().asFile, "--config", "Release", "--parallel", "2")
}
