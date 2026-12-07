import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.kotlin.dsl.*

/** 独立固定支持 Kotlin 2.4 元数据的 R8，避免跟随旧版 SDK Build Tools 的 D8。 */
fun Project.androidCompilerTools(): Configuration = configurations.findByName("androidCompilerTools")
    ?: configurations.create("androidCompilerTools") {
        isCanBeConsumed = false
        isTransitive = false
    }.also { configuration ->
        repositories.exclusiveContent {
            forRepository { repositories.google() }
            filter { includeModule("com.android.tools", "r8") }
        }
        dependencies.add(configuration.name, "com.android.tools:r8:9.5.34")
    }
