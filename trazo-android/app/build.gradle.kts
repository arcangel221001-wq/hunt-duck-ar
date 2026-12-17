import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// Datos de la llave de subida: keystore.properties (fuera de git). Sin ese archivo,
// la versión release sale sin firmar.
val firma = Properties().apply {
    val archivo = rootProject.file("keystore.properties")
    if (archivo.isFile) archivo.inputStream().use { load(it) }
}

android {
    namespace = "io.github.arcangel221001wq.trazo"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.arcangel221001wq.trazo"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
    }

    signingConfigs {
        if (!firma.isEmpty) {
            create("subida") {
                storeFile = rootProject.file(firma.getProperty("storeFile"))
                storePassword = firma.getProperty("storePassword")
                keyAlias = firma.getProperty("keyAlias")
                keyPassword = firma.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("subida")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // La app web (carpeta trazo/ del repositorio) viaja dentro del APK como assets.
    sourceSets {
        getByName("main") {
            assets.directories.add(rootProject.file("../trazo").path)
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        // Avisos de "hay una versión más nueva" dependen de la red, no del código.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

dependencies {
    implementation(libs.androidx.activity)
    implementation(libs.androidx.core)
    implementation(libs.androidx.webkit)
    testImplementation(libs.junit)
}
