import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    // OpenGL ES real sin pantalla: lo usan las pruebas de aquí y las de la app
    id("java-test-fixtures")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

val lwjgl = "3.4.3"
val natives = "natives-linux"

dependencies {
    testImplementation("junit:junit:4.13.2")
    testFixturesApi("org.lwjgl:lwjgl:$lwjgl")
    testFixturesApi("org.lwjgl:lwjgl-egl:$lwjgl")
    testFixturesApi("org.lwjgl:lwjgl-opengles:$lwjgl")
    testFixturesRuntimeOnly("org.lwjgl:lwjgl:$lwjgl:$natives")
    testFixturesRuntimeOnly("org.lwjgl:lwjgl-opengles:$lwjgl:$natives")
}

tasks.test {
    // OpenGL ES real (Mesa, sin pantalla) para probar el motor
    environment("EGL_PLATFORM", "surfaceless")
    systemProperty("trazo.out", layout.buildDirectory.dir("test-out").get().asFile.absolutePath)
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    maxHeapSize = "2g"
}
