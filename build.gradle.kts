import java.util.Properties

buildscript {
    dependencies {
        // AGP brings its own, older Kotlin. This line sets the version for all modules.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.4.1" apply false
    id("com.android.library") version "9.4.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
    id("com.google.devtools.ksp") version "2.3.16" apply false
}

// Build output can live outside the repository: set hed.buildRoot in local.properties.
val local = Properties().apply {
    val f = rootDir.resolve("local.properties")
    if (f.exists()) f.inputStream().use(::load)
}
local.getProperty("hed.buildRoot")?.let { root ->
    allprojects { layout.buildDirectory.set(file("$root/${if (path == ":") "root" else name}")) }
}
