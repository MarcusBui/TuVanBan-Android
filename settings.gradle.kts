pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.10.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // JitPack: Tesseract4Android (cz.adaptech.tesseract4android:4.9.0)
        // chỉ phát hành ở đây, không có trên Maven Central.
        maven("https://jitpack.io")
    }
}
rootProject.name = "TuVanBan"
include(":app")
