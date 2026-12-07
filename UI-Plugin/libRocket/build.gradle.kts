plugins { kotlin("jvm") }

val originalDir = file(providers.gradleProperty("originalDir").getOrElse("libs/1.15"))
dependencies {
    compileOnly(project(":Core"))
    compileOnly(files(originalDir.resolve("game-lib.jar")))
    testImplementation(project(":Core"))
    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }
