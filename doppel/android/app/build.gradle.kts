plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Llave de subida a Google Play: privada, nunca en el repositorio. Se indica con
// las variables DOPPEL_UPLOAD_KEYSTORE (ruta del archivo .p12), DOPPEL_UPLOAD_PASSWORD
// y, si no es «upload», DOPPEL_UPLOAD_ALIAS; o con las propiedades
// doppel.upload.keystore, doppel.upload.password y doppel.upload.alias en
// ~/.gradle/gradle.properties.
fun uploadSetting(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: (findProperty(prop) as String?)?.takeIf { it.isNotBlank() }

val uploadKeystore = uploadSetting("DOPPEL_UPLOAD_KEYSTORE", "doppel.upload.keystore")?.let { file(it) }
val uploadPassword = uploadSetting("DOPPEL_UPLOAD_PASSWORD", "doppel.upload.password")
val uploadAlias = uploadSetting("DOPPEL_UPLOAD_ALIAS", "doppel.upload.alias") ?: "upload"
val hasUploadKey = uploadKeystore != null && uploadPassword != null
if (uploadKeystore != null && !uploadKeystore.isFile) {
    throw GradleException("No existe la llave de subida $uploadKeystore (DOPPEL_UPLOAD_KEYSTORE).")
}

android {
    namespace = "com.doppel.tableta"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.doppel.tableta"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "1.6.0"
        // La app está en español; no hace falta empaquetar las traducciones de las bibliotecas a otros idiomas.
        resourceConfigurations += listOf("es", "en")
    }

    // «doppel»: llave pública del repositorio, para las versiones de prueba (cualquier
    // compilación, local o en GitHub Actions, puede actualizar la app sin desinstalarla).
    // «upload»: la llave de subida a Google Play (ver arriba); Google vuelve a firmar
    // la app con su propia llave antes de instalarla.
    signingConfigs {
        create("doppel") {
            storeFile = file("keystore/doppel.keystore")
            storePassword = "doppel-tableta"
            keyAlias = "doppel"
            keyPassword = "doppel-tableta"
        }
        if (hasUploadKey) {
            create("upload") {
                storeFile = uploadKeystore
                storePassword = uploadPassword
                keyAlias = uploadAlias
                keyPassword = uploadPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (hasUploadKey) "upload" else "doppel")
        }
        debug {
            signingConfig = signingConfigs.getByName("doppel")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric: las pruebas de pantallas necesitan los recursos de la app.
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxHeapSize = "2g" }
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = false
        // Las versiones de las dependencias están fijadas a propósito.
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Iconos de Material (Apache 2.0) para la rueda de 4 dedos; R8 deja solo los usados.
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    // Compra única con Google Play (Billing 8: Google Play exige 8 o posterior hasta agosto de 2027).
    implementation("com.android.billingclient:billing:8.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.6.1")
}

// El App Bundle es lo que se sube a Google Play: firmarlo con la llave pública del
// repositorio la convertiría en la llave de subida, y cualquiera podría usarla.
gradle.taskGraph.whenReady {
    if (!hasUploadKey && allTasks.any { it.path == ":app:bundleRelease" || it.path == ":app:signReleaseBundle" }) {
        throw GradleException(
            "bundleRelease necesita la llave de subida a Google Play: define DOPPEL_UPLOAD_KEYSTORE " +
                "y DOPPEL_UPLOAD_PASSWORD (ver doppel/PUBLICAR.md).",
        )
    }
}
