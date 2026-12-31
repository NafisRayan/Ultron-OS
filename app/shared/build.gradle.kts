import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.serialization)
}

/** The product name comes from new-app/product.json, like everywhere else. */
val productName: String = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"")
    .find(rootDir.resolve("../product.json").readText())!!.groupValues[1]

val productSource = tasks.register("productSource") {
    val name = productName
    val out = layout.buildDirectory.dir("generated/product")
    inputs.property("name", name)
    outputs.dir(out)
    doLast {
        out.get().file("Product.kt").asFile.writeText("package app\n\n/** From product.json. */\nconst val PRODUCT = \"$name\"\n")
    }
}

kotlin {
    android {
        namespace = "app.assistant.shared"
        compileSdk {
            version = release(libs.versions.compileSdkInt.get().toInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
        androidResources { enable = true }
        withHostTest {}
    }

    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_21 } }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName = "assistant"
        browser { commonWebpackConfig { outputFileName = "assistant.js" } }
        binaries.executable()
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    // Desktop, iOS and web draw with Skia; Android has its own bitmaps.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("skia") {
                withJvm()
                withWasmJs()
                group("ios") { withIos() }
            }
        }
    }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain {
            kotlin.srcDir(productSource)
            dependencies {
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
                implementation(libs.compose.resources)
                implementation(libs.compose.material3)
                implementation(libs.ktor.core)
                implementation(libs.serialization.json)
                implementation(libs.coroutines.core)
                implementation(libs.settings)
                implementation(libs.datetime)
                implementation(libs.qrose)
                implementation(libs.filekit)
                implementation(libs.markdown)
                implementation(libs.coil.compose)
                implementation(libs.coil.svg)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
            implementation(libs.ktor.mock)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.coroutines.swing)
            implementation(libs.ktor.cio)
        }
        jvmTest.dependencies {
            implementation(libs.compose.uiTest)
            implementation(libs.settings.test)
        }
        androidMain.dependencies {
            implementation(libs.ktor.okhttp)
            implementation(libs.activity.compose)
            implementation(libs.core.ktx)
        }
        iosMain.dependencies { implementation(libs.ktor.darwin) }
        wasmJsMain.dependencies { implementation(libs.ktor.js) }
    }
}

compose.resources { packageOfResClass = "app.res" }

compose.desktop.application {
    mainClass = "app.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg, TargetFormat.Deb)
        packageName = productName
        packageVersion = "1.0.0"
        linux { packageName = productName.lowercase().replace(' ', '-'); iconFile = file("icons/icon.png") }
        windows { iconFile = file("icons/icon.ico") }
        macOS { iconFile = file("icons/icon.icns") }
    }
}

/** Puts the web app where the Python server serves it. */
tasks.register<Sync>("installWeb") {
    from(tasks.named("wasmJsBrowserDistribution"))
    exclude("*.map")
    val name = productName
    inputs.property("name", name)
    filteringCharset = "UTF-8"
    filesMatching(listOf("index.html", "app.webmanifest")) { filter { it.replace("<title>Assistant<", "<title>$name<").replace("\"Assistant\"", "\"$name\"") } }
    into(rootDir.resolve("../src/jarvis/webapp"))
}
