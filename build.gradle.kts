import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    id("org.jetbrains.dokka") version "2.3.0" apply false
    kotlin("jvm") version "2.4.21" apply false
}

configure(subprojects.filter { it.path != ":Java-Doc" }) {
    apply(plugin = "org.jetbrains.dokka")
    apply(plugin = "org.jetbrains.kotlin.jvm")
    val frameworkLocal = providers.gradleProperty("frameworkLocal").isPresent

    repositories {
        mavenCentral()
        exclusiveContent {
            forRepositories(if (frameworkLocal) mavenLocal() else maven("https://jitpack.io"))
            filter {
                includeGroup(BuildDependencies.FRAMEWORK_GROUP)
                includeModule(if (frameworkLocal) "kim.der.relay-cn" else "com.github.RELAY-CN", "ASM-Framework")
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
