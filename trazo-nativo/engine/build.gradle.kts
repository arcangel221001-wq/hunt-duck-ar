import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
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
    testImplementation("org.lwjgl:lwjgl:$lwjgl")
    testImplementation("org.lwjgl:lwjgl-egl:$lwjgl")
    testImplementation("org.lwjgl:lwjgl-opengles:$lwjgl")
    testRuntimeOnly("org.lwjgl:lwjgl:$lwjgl:$natives")
    testRuntimeOnly("org.lwjgl:lwjgl-opengles:$lwjgl:$natives")
}

tasks.test {
    // OpenGL ES real (Mesa, sin pantalla) para probar el motor
    environment("EGL_PLATFORM", "surfaceless")
    systemProperty("trazo.out", layout.buildDirectory.dir("test-out").get().asFile.absolutePath)
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    maxHeapSize = "2g"
}
