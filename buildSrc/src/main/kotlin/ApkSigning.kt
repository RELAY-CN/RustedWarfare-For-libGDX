import org.gradle.api.Project
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.JavaExec
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.*
import java.io.File

/** 游戏与插件共用签名入口；正式密码只通过子进程环境变量传给 apksigner。 */
fun Project.registerReleaseSigning(aligned: Provider<RegularFile>, toolsDir: Provider<File>, outputName: String) {
    val signed = layout.buildDirectory.file("outputs/$outputName.apk")
    val key = providers.environmentVariable("RW_SIGNING_KEYSTORE")
    val alias = providers.environmentVariable("RW_SIGNING_ALIAS")
    val sign = tasks.register<JavaExec>("signRelease") {
        dependsOn("alignApk")
        classpath = files(toolsDir.map { File(it, "lib/apksigner.jar") })
        mainClass.set("com.android.apksigner.ApkSignerTool")
        inputs.file(aligned)
        outputs.file(signed)
        // 密钥可以轮换，不能复用上一次签名产物。
        outputs.upToDateWhen { false }
        doFirst {
            require(key.isPresent && alias.isPresent) { "Set RW_SIGNING_KEYSTORE and RW_SIGNING_ALIAS" }
            require(!System.getenv("RW_SIGNING_STORE_PASSWORD").isNullOrBlank() &&
                !System.getenv("RW_SIGNING_KEY_PASSWORD").isNullOrBlank()) { "Signing password environment variables are required" }
            signed.get().asFile.parentFile.mkdirs()
            args = listOf("sign", "--ks", key.get(), "--ks-key-alias", alias.get(),
                "--ks-pass", "env:RW_SIGNING_STORE_PASSWORD", "--key-pass", "env:RW_SIGNING_KEY_PASSWORD",
                "--out", signed.get().asFile.absolutePath, aligned.get().asFile.absolutePath)
        }
    }
    tasks.register<JavaExec>("bundleRelease") {
        dependsOn(sign)
        classpath = files(toolsDir.map { File(it, "lib/apksigner.jar") })
        mainClass.set("com.android.apksigner.ApkSignerTool")
        doFirst { args = listOf("verify", "--verbose", signed.get().asFile.absolutePath) }
    }
}
