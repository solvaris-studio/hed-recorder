import java.util.Properties

plugins {
    id("com.android.library")
}

android {
    namespace = "app.hed.hear"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 31
        consumerProguardFiles("consumer-rules.pro")
    }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The models are not in git. With hed.models in local.properties the tests that need them run too.
    testOptions.unitTests.all { t ->
        val local = Properties().apply { rootDir.resolve("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
        local.getProperty("hed.models")?.let { t.systemProperty("hed.models", it) }
        local.getProperty("hed.clips")?.let { t.systemProperty("hed.clips", it) }
    }
}

dependencies {
    api(project(":core-audio"))
    // Held at 1.28.0. From 1.29.0 the Android library has Microsoft's telemetry built into it, which F-Droid and our "no tracking" do not allow.
    // Before raising it, look inside libonnxruntime.so of the new one for "events.data.microsoft.com".
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.28.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
