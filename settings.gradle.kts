pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Dial"
// The browser only needs the rules; without the other tools this one builds alone: -Pdial.web=only
if (providers.gradleProperty("dial.web").orNull != "only") include(":app", ":desktop")
include(":rules")
project(":rules").projectDir = file("web/core")
