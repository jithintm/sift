pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }
dependencyResolutionManagement { repositories { mavenCentral(); google() } }
rootProject.name = "sift-tear"

// The host library comes from a Tear checkout that run.sh fetches.
includeBuild(".tear/hosts/kotlin")
