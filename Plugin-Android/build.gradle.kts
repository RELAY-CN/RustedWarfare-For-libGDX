plugins { `java-library` }

val sdk = providers.gradleProperty("androidSdk").orElse(providers.environmentVariable("ANDROID_HOME"))
dependencies { compileOnly(files(sdk.map { File(it, "platforms/android-35/android.jar") })) }
tasks.compileJava { options.encoding = "UTF-8" }
