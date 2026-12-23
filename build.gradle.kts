import java.util.Properties

buildscript {
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0") }
}
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
    id("org.jetbrains.compose") version "1.13.0" apply false
    id("io.github.takahirom.roborazzi") version "1.82.0" apply false
}

// A short build folder keeps Windows paths under 260 characters; set dial.buildDir in local.properties.
val local = Properties().apply { file("local.properties").takeIf { it.exists() }?.reader()?.use { load(it) } }
local.getProperty("dial.buildDir")?.let { dir -> allprojects { layout.buildDirectory.set(file("$dir/${project.name}")) } }
