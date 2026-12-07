plugins {
    id("org.jetbrains.dokka")
}

repositories { mavenCentral() }

dependencies {
    dokka(project(":Core"))
    dokka(project(":Desktop"))
    dokka(project(":Android"))
    dokka(project(":RmlUi"))
    dokka(project(":UI-Plugin:libRocket"))
    dokka(project(":UI-Plugin:RmlUi-libRocket"))
    dokka(project(":UI-Plugin:MaterialDesign"))
    dokka(project(":UI-Plugin:HumanInterfaceGuidelines"))
    dokka(project(":UI-Plugin:FluentDesign"))
    dokka(project(":Desktop-LwJGL3"))
}

dokka {
    moduleName.set(rootProject.name)
    dokkaPublications.named("html") {
        outputDirectory.set(layout.projectDirectory.dir("pages/snapshot"))
    }
}
