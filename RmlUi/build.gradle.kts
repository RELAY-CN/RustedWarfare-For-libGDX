plugins { `java-library` }

dependencies { api(project(":Core")) }

val nativeBuild = layout.buildDirectory.dir("native")
val configureNative by tasks.registering(Exec::class) {
    inputs.dir("Native")
    outputs.file(nativeBuild.map { it.file("CMakeCache.txt") })
    commandLine("cmake", "-S", file("Native"), "-B", nativeBuild.get().asFile, "-DCMAKE_BUILD_TYPE=Release")
    doFirst {
        providers.gradleProperty("rmluiSourceDir").orNull?.let { args("-DRMLUI_SOURCE_DIR=$it") }
        providers.gradleProperty("nativeCmakeArgs").orNull?.split(';')?.let { args(it) }
    }
}
tasks.register<Exec>("buildNative") {
    dependsOn(configureNative)
    inputs.dir("Native")
    outputs.dir(nativeBuild)
    commandLine("cmake", "--build", nativeBuild.get().asFile, "--config", "Release", "--parallel", "2")
}
