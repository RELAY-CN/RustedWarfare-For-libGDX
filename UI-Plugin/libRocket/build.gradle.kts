plugins { kotlin("jvm") }

val originalDir = file(providers.gradleProperty("originalDir").getOrElse("libs/1.15"))
dependencies {
    compileOnly(project(":Core"))
    compileOnly(files(originalDir.resolve("game-lib.jar")))
    testImplementation(project(":Core"))
    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }

val originalUi = fileTree(originalDir) {
    include("assets/gui/**", "assets/translations/**", "res/drawable/**", "font/*.ttf", "font/*.otf")
}
val assetIndex = tasks.register("indexOriginalUi") {
    inputs.files(originalUi)
    val index = layout.buildDirectory.file("generated/librocket-assets.list")
    outputs.file(index)
    doLast {
        check(originalDir.resolve("assets/gui/mainMenu.rml").isFile) { "Original UI assets missing; set -PoriginalDir" }
        index.get().asFile.apply {
            parentFile.mkdirs()
            writeText(originalUi.files.map { it.relativeTo(originalDir).invariantSeparatorsPath }.sorted().joinToString("\n"))
        }
    }
}
tasks.processResources {
    from(originalUi) { into("original-ui") }
    from(assetIndex)
}
