plugins { kotlin("jvm") }

dependencies {
    compileOnly(project(":Core"))
    testImplementation(project(":Core"))
}

val uiBoundaryCheck by tasks.registering(JavaExec::class) {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("kim.der.relaycn.rwgdx.material.UiBoundaryCheck")
}
tasks.check { dependsOn(uiBoundaryCheck) }
