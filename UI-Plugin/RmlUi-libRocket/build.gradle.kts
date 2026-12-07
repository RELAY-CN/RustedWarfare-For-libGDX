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

tasks.register<Exec>("verifyDesktopNative") {
    dependsOn(desktopPluginJar)
    doFirst {
        commandLine(File(System.getProperty("java.home"), "bin/java"), "--class-path",
            files(desktopPluginJar.flatMap { it.archiveFile }, configurations.runtimeClasspath).asPath,
            rootProject.file("scripts/RmlNativeSmoke.java"))
    }
}

tasks.register<JavaExec>("verifyOriginalScripts") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "kim.der.relaycn.rwgdx.originalrml.OriginalRmlScriptsCheckKt"
}
