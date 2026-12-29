import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    id("org.jetbrains.dokka") version "2.3.0" apply false
    kotlin("jvm") version "2.4.21" apply false
}

configure(subprojects.filter { it.path != ":Java-Doc" }) {
    apply(plugin = "org.jetbrains.dokka")
    apply(plugin = "org.jetbrains.kotlin.jvm")

    repositories {
        mavenCentral()
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter {
                includeGroup(BuildDependencies.FRAMEWORK_GROUP)
                includeModule("com.github.RELAY-CN", "ASM-Framework")
            }
        }
    }
    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    extensions.configure<KotlinJvmProjectExtension> {
        compilerOptions.jvmTarget = JvmTarget.JVM_1_8
    }
}

configure(subprojects.filter { it.path.startsWith(":UI-Plugin:") }) {
    apply<UiPluginPackaging>()
}
