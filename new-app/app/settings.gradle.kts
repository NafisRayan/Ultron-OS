rootProject.name = "assistant"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":shared")

// The Android app needs the Android SDK. Without one, desktop, web and iOS still build.
val hasAndroidSdk = file("local.properties").let { it.exists() && "sdk.dir" in it.readText() } ||
    listOf("ANDROID_HOME", "ANDROID_SDK_ROOT").any { !System.getenv(it).isNullOrBlank() }
if (hasAndroidSdk) include(":androidApp")
