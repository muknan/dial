import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// The mpv video engine (libmpv-2.dll) isn't in the repo: put its folder in local.properties as dial.mpv.
val mpv: String? = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use { load(it) } }.getProperty("dial.mpv")

kotlin { jvmToolchain(21) }
sourceSets {
    main { kotlin.srcDirs("src", "../shared/src"); resources.srcDirs("../shared/assets") }
    test { kotlin.srcDirs("test", "../shared/test") }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.code.gson:gson:2.15.0")
    implementation("net.sf.kxml:kxml2:2.2.2")
    implementation("org.json:json:20261213")
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    implementation("net.java.dev.jna:jna:5.19.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
}

tasks.test {
    mpv?.let { systemProperty("jna.library.path", it) }
    systemProperty("dial.shots", layout.buildDirectory.dir("shots").get().asFile.path)
    listOf("dial.clips", "dial.only").forEach { k -> providers.gradleProperty(k).orNull?.let { systemProperty(k, it) } }
    maxHeapSize = "3g"
    testLogging { showStandardStreams = true }
}

compose.desktop {
    application {
        mainClass = "app.dial.tv.MainKt"
        mpv?.let { jvmArgs += "-Djna.library.path=$it" }
        jvmArgs += listOf("-Xmx768m", "-Ddial.version=1.3")
    }
}
