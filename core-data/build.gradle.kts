plugins {
    id("com.android.library")
    id("com.google.devtools.ksp")
}

android {
    namespace = "app.hed.data"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 31 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core-audio"))
    api("androidx.room3:room3-runtime:3.0.3")
    ksp("androidx.room3:room3-compiler:3.0.3")
    implementation("androidx.sqlite:sqlite-bundled:2.7.1")
}
