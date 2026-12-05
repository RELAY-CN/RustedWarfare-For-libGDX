plugins {
    id("org.jetbrains.dokka")
}

repositories { mavenCentral() }

dependencies {
    dokka(project(":Core"))
    dokka(project(":Desktop"))
    dokka(project(":Android"))
    dokka(project(":RmlUi"))
    dokka(project(":Plugin-ClassicUi"))
    dokka(project(":Desktop-LwJGL3"))
}

dokka {
    moduleName.set(rootProject.name)
    dokkaPublications.named("html") {
        outputDirectory.set(layout.projectDirectory.dir("pages/snapshot"))
    }
}
