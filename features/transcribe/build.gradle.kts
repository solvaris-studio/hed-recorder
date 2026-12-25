import java.util.Properties

plugins {
    id("com.android.library")
}

android {
    namespace = "app.hed.text"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "30.0.16248370"
    defaultConfig {
        minSdk = 31
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                arguments += "-DCMAKE_BUILD_TYPE=Release"
                arguments += "-DANDROID_STL=c++_shared"
                // An existing copy of whisper.cpp saves the download: hed.whisper in local.properties.
                val local = Properties().apply { rootDir.resolve("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
                local.getProperty("hed.whisper")?.let { arguments += "-DFETCHCONTENT_SOURCE_DIR_WHISPER=$it" }
            }
        }
    }
    buildFeatures { aidl = true }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.1.2"
            buildStagingDirectory = layout.buildDirectory.dir("cxx").get().asFile
        }
    }
    androidResources { noCompress += "bin" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // With hed.model in local.properties, a real model (or a folder of them) is tried with the check that a model is all here.
    testOptions.unitTests.all { t ->
        val local = Properties().apply { rootDir.resolve("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
        local.getProperty("hed.model")?.let { t.systemProperty("hed.model", it) }
    }
}

dependencies {
    api(project(":core-audio"))
    implementation("androidx.core:core-ktx:1.20.0")
    // Only for the backup, inside Gate: Android's own client cannot ask PROPFIND, MKCOL and MOVE, and has no limit for writing.
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
