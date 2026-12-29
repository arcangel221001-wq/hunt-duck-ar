import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/** La versión completa: la página de Trazo (../trazo-rueda-color/index.html) y sus letras van dentro de la app, en assets/web. */
abstract class WebPage : DefaultTask() {
    @get:InputFile abstract val page: RegularFileProperty
    @get:InputDirectory abstract val fonts: DirectoryProperty
    @get:OutputDirectory abstract val out: DirectoryProperty
    @TaskAction fun copy() {
        val d = File(out.get().asFile, "web")
        d.deleteRecursively()
        page.get().asFile.copyTo(File(d, "index.html"), overwrite = true)
        // con las licencias de las letras (SIL OFL), que tienen que ir con ellas
        fonts.get().asFile.copyRecursively(File(d, "fonts"), overwrite = true)
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.arcangel221001wq.trazo"
    compileSdk = 36

    defaultConfig {
        // instalable junto a la versión web de Trazo, sin tocar sus dibujos
        applicationId = "io.github.arcangel221001wq.trazo2"
        minSdk = 29
        targetSdk = 36
        versionCode = 15
        versionName = "2.11"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // pruebas de la interfaz en la JVM (Robolectric con gráficos nativos): capturas de las pantallas sin dispositivo
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "3g"
                // Robolectric descarga las bibliotecas de Android del espejo de Maven Central en Google
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
                it.systemProperty("robolectric.dependency.repo.id", "central-google")
                // OpenGL ES real (Mesa, sin pantalla) para probar la app dibujando de verdad
                it.environment("EGL_PLATFORM", "surfaceless")
            }
        }
    }
    packaging { resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin") } }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

val webPage = tasks.register<WebPage>("webPage") {
    page.set(rootProject.file("../trazo-rueda-color/index.html"))
    fonts.set(rootProject.file("../trazo-rueda-color/fonts"))
}
androidComponents {
    onVariants { v -> v.sources.assets?.addGeneratedSourceDirectory(webPage, WebPage::out) }
}

dependencies {
    implementation(project(":engine"))
    implementation(platform("androidx.compose:compose-bom:2025.09.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.input:input-motionprediction:1.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation(testFixtures(project(":engine")))
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
