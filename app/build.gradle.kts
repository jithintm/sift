import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing is read from a file outside the repository.
val signing = Properties().apply {
    val f = file(System.getProperty("user.home") + "/.android-keys/sift.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// The Firebase project's public identifiers. Without the file the app builds with sync switched off.
@Suppress("UNCHECKED_CAST")
val firebase: Map<String, String> = file("google-services.json").takeIf { it.exists() }?.let { f ->
    val root = groovy.json.JsonSlurper().parse(f) as Map<String, Any>
    val info = root["project_info"] as Map<String, Any>
    val client = (root["client"] as List<Map<String, Any>>).first()
    mapOf(
        "PROJECT" to info["project_id"] as String,
        "APP" to (client["client_info"] as Map<String, Any>)["mobilesdk_app_id"] as String,
        "KEY" to (client["api_key"] as List<Map<String, Any>>).first()["current_key"] as String,
        "WEB_CLIENT" to (client["oauth_client"] as List<Map<String, Any>>).first { (it["client_type"] as Number).toInt() == 3 }["client_id"] as String,
    )
} ?: emptyMap()

android {
    namespace = "com.jithintm.sift"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.jithintm.sift"
        minSdk = 29
        targetSdk = 37
        versionCode = 32
        versionName = "0.5.0-beta.1"
        listOf("PROJECT", "APP", "KEY", "WEB_CLIENT").forEach {
            buildConfigField("String", "FIREBASE_$it", "\"${firebase[it] ?: ""}\"")
        }
        buildConfigField("String", "EMULATOR_HOST", "\"\"")
    }
    signingConfigs {
        if (signing.containsKey("storeFile")) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
        }
    }
    buildTypes {
        // -PemulatorHost=10.0.2.2 makes a debug build that talks to the local Firebase emulators.
        debug { buildConfigField("String", "EMULATOR_HOST", "\"${findProperty("emulatorHost") ?: ""}\"") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // The release build pointed at the local emulators, to test sync as it ships. Never published.
        create("trial") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            buildConfigField("String", "EMULATOR_HOST", "\"10.0.2.2\"")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    // PdfBox brings Bouncy Castle; its post-quantum tables are megabytes no PDF uses.
    // Dex is compressed because Sift is downloaded from GitHub, where download size is what counts.
    packaging {
        resources.excludes += "org/bouncycastle/pqc/**"
        dex.useLegacyPackaging = true
    }
    androidResources {
        // The app is in English; libraries bring dozens of other languages.
        localeFilters += "en"
        // PDFBox's Chinese, Japanese and Korean character maps. No Indian bank statement uses them.
        ignoreAssetsPattern = "!.svn:!.git:!.DS_Store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~:" +
            listOf("UniCNS*", "UniGB*", "UniJIS*", "UniKS*", "Adobe-CNS1*", "Adobe-GB1*", "Adobe-Japan*", "Adobe-Korea*",
                "GB*", "ETen*", "KSC*", "HKscs*", "B5pc*", "CNS-*", "90*", "83pv*", "Add-*", "Ext-*", "EUC-*").joinToString(":") { "!$it" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    implementation("com.google.crypto.tink:tink-android:1.24.0")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
