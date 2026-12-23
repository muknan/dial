import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// The mpv video engine (libmpv-2.dll) isn't in the repo: put its folder in local.properties as dial.mpv.
val mpv: String? = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use { load(it) } }.getProperty("dial.mpv")

version = "1.3.0"

abstract class Beside : DefaultTask() {
    @get:org.gradle.api.tasks.InputFiles abstract val from: ConfigurableFileCollection
    @get:org.gradle.api.tasks.OutputDirectory abstract val destinationDirectory: DirectoryProperty
    @org.gradle.api.tasks.TaskAction fun copy() { val to = destinationDirectory.get().dir("windows").asFile; to.mkdirs(); from.files.filter { it.exists() }.forEach { it.copyTo(to.resolve(it.name), true) } }
}
val engine = tasks.register<Beside>("engine") { mpv?.let { from.from("$it/libmpv-2.dll") }; destinationDirectory = layout.buildDirectory.dir("beside") }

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
    listOf("dial.clips", "dial.only", "dial.same").forEach { k -> providers.gradleProperty(k).orNull?.let { systemProperty(k, it) } }
    maxHeapSize = "3g"
    testLogging { showStandardStreams = true }
}

compose.desktop {
    application {
        mainClass = "app.dial.tv.MainKt"
        jvmArgs += listOf("-Xmx768m", "-Ddial.version=$version")
        nativeDistributions {
            packageName = "Dial"; packageVersion = "$version"; description = "Dial"; vendor = "Dial"
            // Beside the program: the video engine. Java's own parts: only the ones it uses.
            appResourcesRootDir = engine.map { it.destinationDirectory.get() }
            modules("java.sql", "java.naming", "jdk.unsupported", "jdk.crypto.ec")
            windows { iconFile = file("dial.ico") }
        }
        buildTypes.release.proguard.isEnabled = false
    }
}

// The packaged program on a pretend provider: -Pdial.exe, -Pdial.clips, -Pdial.seconds.
tasks.register<JavaExec>("tryOut") {
    classpath = sourceSets.test.get().runtimeClasspath; mainClass = "app.dial.tv.TryKt"
    mpv?.let { systemProperty("jna.library.path", it) }
    args(listOf("dial.exe", "dial.clips", "dial.seconds").map { providers.gradleProperty(it).getOrElse("") })
}
