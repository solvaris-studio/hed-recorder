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
        versionCode = 15 // goes up with every build that leaves the computer, so that an older one is not installed over it
        versionName = "0.20.0"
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
            // Shrunk, not optimized: the optimizer wrote code for JobService.run that Android refuses to load, so every export, backup
            // and restore of the release build closed the app. The debug build, which the tests run, does not show this.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // AGP writes into the APK the commit of the folder that it builds in. The same code in another folder would then not give the same bytes.
            vcsInfo.include = false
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
    bundle { language { enableSplit = false } } // texts are also read in languages that are not the phone's (Languages.kt)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Where the modules keep what the tests read, wherever their folders are. The lab is not part of the app.
val manifests = rootProject.subprojects.filter { it.name != "lab" }.map { it.file("src/main/AndroidManifest.xml") }
val recorderTexts = project(":core-audio").file("src/main/res")

// Tests read these too, and without this a change in them alone would not run the tests again.
tasks.withType<Test>().configureEach {
    systemProperty("hed.manifests", manifests.joinToString(File.pathSeparator))
    systemProperty("hed.recorderTexts", recorderTexts.path)
    inputs.files(
        rootProject.file("PRIVACY.md"), rootProject.fileTree("public") { include("**/PRIVACY.md") }, rootProject.fileTree("docs") { include("*/PRIVACY.md") },
        manifests,
        fileTree("src/main/res"), fileTree(recorderTexts),
    )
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
    testImplementation("org.json:json:20240303")
}
