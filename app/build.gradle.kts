plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.hed.recorder"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "30.0.16248370" // strips the debug symbols from the transcription engine
    defaultConfig {
        applicationId = "io.github.solvaris_studio.hed"
        minSdk = 31
        targetSdk = 37
        versionCode = 14 // goes up with every build that leaves the computer, so that an older one is not installed over it
        versionName = "0.12.0"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        // Phones only. The emulator needs the other one, and each of them is large.
        debug { ndk { abiFilters += listOf("arm64-v8a", "x86_64") } }
        release {
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // Fast like a release, signed with the local debug key. For trying out and measuring, not for distribution.
        create("preview") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        // The preview build with the test hooks, to measure with many recordings.
        create("bench") {
            initWith(getByName("preview"))
            ndk { abiFilters += "x86_64" }
            matchingFallbacks += "release"
        }
    }
    sourceSets.getByName("bench") {
        kotlin.directories += "src/debug/kotlin"
        manifest.srcFile("src/debug/AndroidManifest.xml")
    }
    packaging { jniLibs.excludes += "**/libparakeet.so" } // comes with whisper.cpp, for other models
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core-audio"))
    implementation(project(":core-data"))
    implementation(project(":core-design"))
    implementation(project(":transcribe"))
    implementation(project(":hear"))
    implementation(project(":backup"))
    implementation(project(":automation"))
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    testImplementation("junit:junit:4.13.2")
}
