plugins { kotlin("jvm") }

val originalDir = file(providers.gradleProperty("originalDir").getOrElse("libs/1.15"))
dependencies {
    compileOnly(project(":Core"))
    compileOnly(files(originalDir.resolve("game-lib.jar")))
    testImplementation(project(":Core"))
    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }

val linux = System.getProperty("os.name") == "Linux"
val windows = System.getProperty("os.name").startsWith("Windows")
val nativeBuild = layout.buildDirectory.dir("native-dependencies")
if (linux || windows) {
    val fontLibrary = nativeBuild.map { it.file(if (windows) "_deps/freetype-build/Release/freetype.dll" else "_deps/freetype-build/libfreetype.so.6") }
    val configureFont by tasks.registering(Exec::class) {
        inputs.dir("Native")
        inputs.property("freetypeSourceDir", providers.gradleProperty("freetypeSourceDir").orElse(""))
        outputs.file(nativeBuild.map { it.file("CMakeCache.txt") })
        commandLine(providers.gradleProperty("cmakeExecutable").getOrElse("cmake"), "--fresh",
            "-S", file("Native"), "-B", nativeBuild.get().asFile, "-DCMAKE_BUILD_TYPE=Release")
        doFirst {
            if (windows) args("-G", "Ninja Multi-Config")
            providers.gradleProperty("ninjaExecutable").orNull?.let { args("-DCMAKE_MAKE_PROGRAM=$it") }
            providers.gradleProperty("freetypeSourceDir").orNull?.let { args("-DFETCHCONTENT_SOURCE_DIR_FREETYPE=$it") }
        }
    }
    val buildFont by tasks.registering(Exec::class) {
        dependsOn(configureFont)
        inputs.dir("Native")
        outputs.file(fontLibrary)
        commandLine(providers.gradleProperty("cmakeExecutable").getOrElse("cmake"), "--build",
            nativeBuild.get().asFile, "--config", "Release", "--parallel", "4")
    }
    tasks.jar {
        dependsOn(buildFont)
        from(fontLibrary) {
            into("META-INF/natives/librocket/${if (windows) "windows-x86_64" else "linux-x86_64"}")
        }
    }
}

tasks.jar {
    val natives = rootProject.file("Desktop-LwJGL3/libs/natives")
    listOf("windows-x86" to "windows-x86", "windows-x64" to "windows-x86_64", "linux-x64" to "linux-x86_64").forEach { (source, platform) ->
        from(natives.resolve(source)) {
            include("*rocket*", "*Rocket*", "freetype*", "libgcc*", "libstdc++*", "zlib*")
            if (windows && source == "windows-x64") exclude("freetype.dll")
            into("META-INF/natives/librocket/$platform")
        }
    }
}
