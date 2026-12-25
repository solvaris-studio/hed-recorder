import java.util.Properties

val local = Properties().apply { rootDir.resolve("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
// Google Drive needs a Google Cloud project before it works, so it is left out unless local.properties says hed.drive=true. See GOOGLE-DRIVE.md in docs.
val drive = local.getProperty("hed.drive") == "true"
// The app key of whoever builds the app, as hed.dropbox=<key>. It is not a secret. Without it there is no Dropbox in the app. See DROPBOX.md in docs.
val dropbox = local.getProperty("hed.dropbox").orEmpty().trim().also { require(it.matches(Regex("[A-Za-z0-9]*"))) { "hed.dropbox in local.properties is not an app key" } }

plugins {
    id("com.android.library")
}

android {
    namespace = "app.hed.backup"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 31
        buildConfigField("String", "DROPBOX", "\"$dropbox\"")
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // With hed.rclone in local.properties, the path of rclone, WebDAV and S3 are also tested against a real server on this computer. hed.rclone.files: an empty folder for what it keeps meanwhile.
    testOptions.unitTests.all { t -> for (n in listOf("hed.rclone", "hed.rclone.files")) local.getProperty(n)?.let { t.systemProperty(n, it) } }
}

androidComponents.onVariants { it.sources.kotlin?.addStaticSourceDirectory(if (drive) "src/drive/kotlin" else "src/nodrive/kotlin") }

dependencies {
    api(project(":core-audio"))
    api(project(":transcribe"))
    implementation(project(":automation"))
    implementation(project(":core-data")) // the smart folders, which are settings too
    // Only to ask the owner for the permission to their Drive. What is sent goes through Gate.
    if (drive) implementation("com.google.android.gms:play-services-auth:22.0.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
