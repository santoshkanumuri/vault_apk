import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.github.triplet.play")
}

val privateSigningProperties = Properties()
val privateSigningFile = file(
    System.getenv("NUVORI_SIGNING_PROPERTIES")
        ?: "${System.getProperty("user.home")}/.private-vault-signing/signing.properties"
)
if (privateSigningFile.exists()) privateSigningFile.inputStream().use { privateSigningProperties.load(it) }

android {
    namespace = "com.privatevault.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.application.private_vault"
        minSdk = 29
        targetSdk = 36
        versionCode = 89
        versionName = "2.5.10"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Auto sync: a foreground service that keeps Wi-Fi sync listening. Off in the "play" build (see below).
        buildConfigField("boolean", "AUTO_SYNC", "true")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (privateSigningFile.exists()) {
            create("privateRelease") {
                storeFile = file(privateSigningProperties.getProperty("storeFile"))
                // Security review L-14: the password comes from Credential Manager through
                // scripts/release-build.ps1. A password still in the file keeps working.
                val signingPassword = System.getenv("NUVORI_SIGNING_PASSWORD")
                storePassword = privateSigningProperties.getProperty("storePassword") ?: signingPassword
                keyAlias = privateSigningProperties.getProperty("keyAlias")
                keyPassword = privateSigningProperties.getProperty("keyPassword") ?: signingPassword
            }
        }
    }

    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Collect native symbols when dependencies supply them; stripped AARs cannot recover them.
            ndk.debugSymbolLevel = "FULL"
            if (privateSigningFile.exists()) signingConfig = signingConfigs.getByName("privateRelease")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The Google Play build (`bundlePlay`): the release build without Auto sync. Google Play allows a foreground
        // service only while a task runs, not one that waits for devices, so this build has no foreground service
        // permission (src/play/AndroidManifest.xml). Wi-Fi sync runs when Nuvori opens, a change is saved or the
        // user taps Sync now; Google Drive sync runs in the background as before. The website APK
        // (`assembleRelease`) keeps Auto sync. Same app ID, version and signing key, so either updates the other.
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "AUTO_SYNC", "false")
        }
    }
    packaging { resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") }

    // Only the "play" build goes to Google Play (`:app:publishPlayBundle`, run through
    // scripts/release-build.ps1 so the bundle is signed). The website APK and debug builds never upload.
    playConfigs {
        register("play") { enabled.set(true) }
    }
}

// Google Play upload settings. The service account key stays outside the repository, next to the
// signing key; see docs/PUBLISHING.md. Override the file with NUVORI_PLAY_CREDENTIALS.
play {
    enabled.set(false)
    serviceAccountCredentials.set(file(
        System.getenv("NUVORI_PLAY_CREDENTIALS")
            ?: "${System.getProperty("user.home")}/.private-vault-signing/play-service-account.json"
    ))
    defaultToAppBundles.set(true)
    // Production by default; `--track internal` sends a test release instead.
    track.set("production")
}

dependencies {
    implementation(project(":watchcommon"))
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials.providerevents:providerevents:1.0.0-alpha06")
    implementation("androidx.credentials.providerevents:providerevents-play-services:1.0.0-alpha06")
    implementation("com.webauthn4j:webauthn4j-core:0.31.10.RELEASE")
    implementation("androidx.autofill:autofill:1.1.0")
    implementation("org.apache.commons:commons-csv:1.14.1")
    implementation("com.google.code.gson:gson:2.13.2")
    // Master password strength (security review SEC-4): zxcvbn and its English word lists, offline.
    implementation("com.nulab-inc:zxcvbn:1.9.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.fragment:fragment-ktx:1.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.compose.ui:ui:1.6.8")
    implementation("androidx.compose.ui:ui-tooling-preview:1.6.8")
    implementation("androidx.compose.foundation:foundation:1.6.8")
    implementation("androidx.compose.material3:material3:1.2.1")
    implementation("androidx.compose.material:material-icons-extended:1.6.8")
    implementation("androidx.biometric:biometric:1.2.0-alpha05")
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    implementation("androidx.sqlite:sqlite:2.7.0")
    // This SQLCipher Android line supports 16 KB memory pages; verify native alignment on release.
    implementation("net.zetetic:sqlcipher-android:4.20.0@aar")
    implementation("com.google.protobuf:protobuf-java:3.25.5")
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    // Google Drive sync: Identity authorization for the drive.appdata scope (no client ID in the app).
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    // Update reminders for copies installed from Google Play: asks the Play Store app on the phone for a newer
    // version and runs Play's own update screens. There is no Nuvori server; nothing else is sent.
    implementation("com.google.android.play:app-update:2.1.0")
    implementation("com.google.android.play:app-update-ktx:2.1.0")
    implementation("com.google.crypto.tink:tink-android:1.23.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.github.devnied.emvnfccard:library:3.2.0")
    // The EMV parser must never log card responses, even in debug builds.
    implementation("org.slf4j:slf4j-nop:1.7.36")
    ksp("androidx.room:room-compiler:2.8.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.20.0")
    // The real org.json for JVM unit tests (android.jar's copy is a stub there).
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.6.8")
    debugImplementation("androidx.compose.ui:ui-tooling:1.6.8")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.6.8")
}
