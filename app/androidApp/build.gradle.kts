import org.jetbrains.kotlin.gradle.dsl.JvmTarget

import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

val productName = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").find(rootDir.resolve("../product.json").readText())!!.groupValues[1]

// Release signing comes from keystore.properties next to this file (not in git).
val keystoreProps = file("keystore.properties").takeIf { it.exists() }?.let {
    Properties().apply { it.inputStream().use { stream -> load(stream) } }
}

android {
    namespace = "app.assistant"
    compileSdkVersion(libs.versions.compileSdk.get())
    defaultConfig {
        applicationId = "app.assistant"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
        resValue("string", "app_name", productName)
    }
    signingConfigs {
        if (keystoreProps != null) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystoreProps != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    buildFeatures { resValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
    implementation(project(":shared"))
    implementation(libs.activity.compose)
}
