import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec

// The naming, merging and sorting rules of the TV app, compiled for browsers. src/java stands in for the few parts of Java they use.
plugins { id("org.jetbrains.kotlin.multiplatform") }

plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin> { the<NodeJsEnvSpec>().download = false }

kotlin {
    js {
        outputModuleName = "rules"; useEsModules(); nodejs(); binaries.library()
        compilerOptions { target = "es2015"; freeCompilerArgs.addAll("-Xir-minimized-member-names=true") }
    }
    sourceSets { jsMain { kotlin.srcDirs("src", "../../shared/src/app/dial/tv/core"); languageSettings.optIn("kotlin.js.ExperimentalJsExport") } }
}
