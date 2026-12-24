import java.util.Properties

// Google Drive needs a Google Cloud project before it works, so it is left out unless local.properties says hed.drive=true. See GOOGLE-DRIVE.md in docs.
val drive = Properties().apply { rootDir.resolve("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }.getProperty("hed.drive") == "true"

plugins {
    id("com.android.library")
}

android {
    namespace = "app.hed.backup"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 31 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents.onVariants { it.sources.kotlin?.addStaticSourceDirectory(if (drive) "src/drive/kotlin" else "src/nodrive/kotlin") }

dependencies {
    api(project(":core-audio"))
    api(project(":transcribe"))
    implementation(project(":automation"))
    // Only to ask the owner for the permission to their Drive. What is sent goes through Gate.
    if (drive) implementation("com.google.android.gms:play-services-auth:22.0.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
