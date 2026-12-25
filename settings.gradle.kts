pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "hed"
include(":app", ":core-audio", ":core-data", ":core-design", ":transcribe", ":hear", ":backup", ":automation")

// The folders are grouped under core/ and features/. The names of the modules, and so of their tasks, are not.
for (name in listOf("audio", "data", "design")) project(":core-$name").projectDir = file("core/$name")
for (name in listOf("transcribe", "hear", "backup", "automation")) project(":$name").projectDir = file("features/$name")
