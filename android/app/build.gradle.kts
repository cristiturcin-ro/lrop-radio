plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Numărul versiunii vine din GitHub Actions (numărul rulării); local rămâne 1.
val buildNo = (System.getenv("LROP_BUILD_NUMBER") ?: "1").toInt()

// Interfața: fișierele site-ului din rădăcina repo-ului + cele doar pentru aplicație (android/web).
// Se copiază la fiecare build, deci o schimbare în mobile.html / channels.js ajunge singură în APK.
val repoRoot = rootDir.parentFile
val webOut = layout.buildDirectory.dir("generated/webassets")
val copyWeb by tasks.registering(Sync::class) {
    from(repoRoot) {
        include("mobile.html", "index.html", "channels.js", "sdr.js", "help.js", "keepalive.js",
            "manifest.webmanifest", "icon-192.png", "icon-512.png", "icon-maskable-512.png")
    }
    from(rootDir.resolve("web"))
    into(webOut.map { it.dir("web") })
}

android {
    namespace = "ro.lrop.radio"
    compileSdk = 35

    defaultConfig {
        applicationId = "ro.lrop.radio"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNo
        versionName = "1.0.$buildNo"
    }

    // Cheia de semnare: în GitHub Actions din secretele repo-ului; local (fără ele) se folosește cheia de debug.
    val ks = System.getenv("LROP_KEYSTORE")
    signingConfigs {
        if (ks != null && file(ks).exists()) {
            create("release") {
                storeFile = file(ks)
                storePassword = System.getenv("LROP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("LROP_KEY_ALIAS")
                keyPassword = System.getenv("LROP_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    sourceSets["main"].assets.srcDir(webOut)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

tasks.named("preBuild") { dependsOn(copyWeb) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")   // un KiwiSDR fals pentru teste
    testImplementation("org.robolectric:robolectric:4.14.1")             // ExoPlayer real în testele JVM
    testImplementation("androidx.media3:media3-test-utils-robolectric:1.5.1")
    testImplementation("androidx.media3:media3-test-utils:1.5.1")
    testImplementation("androidx.test:core:1.6.1")      // org.json-ul Android nu există în testele JVM
}
