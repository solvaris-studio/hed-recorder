# See the release build type in build.gradle.kts.
-dontoptimize
# The log tells where an error was by class and line, and filters on app.hed. The source is open, so nothing is hidden by renaming.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
