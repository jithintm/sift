plugins {
    kotlin("jvm") version "2.4.21"
    application
}

// The app's real logic, compiled for the JVM. Only the two classes that need Android are left out.
sourceSets.main {
    kotlin.srcDir("../app/src/main/java/com/jithintm/sift")
    kotlin.include("*.kt", "core/**", "data/Library.kt", "com/**")
    kotlin.exclude("core/Parser.kt")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation("dev.tear:tear-host:0.1.0")
    implementation("com.google.crypto.tink:tink:1.24.0")
    implementation("org.json:json:20240303")
}

application {
    applicationName = "sift-tear"
    mainClass.set("MainKt")
}
