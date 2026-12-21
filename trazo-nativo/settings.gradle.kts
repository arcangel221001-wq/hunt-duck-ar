pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Robolectric (solo pruebas) desde el espejo oficial de Maven Central en Google: sus archivos grandes,
        // en Maven Central, redirigen a otro espejo
        maven("https://maven-central.storage-download.googleapis.com/maven2") { content { includeGroup("org.robolectric") } }
        mavenCentral()
    }
}
rootProject.name = "trazo-nativo"
include(":engine", ":app")
