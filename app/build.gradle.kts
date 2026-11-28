import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.xrimageviewer"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.example.xrimageviewer"
        minSdk = 29
        targetSdk = 35
        versionCode = 20
        versionName = "0.6.10"
    }
    // Release signing reads a local, uncommitted keystore.properties (storeFile, storePassword, keyAlias,
    // keyPassword). Without it the release build is produced unsigned, for Play App Signing upload keys
    // to be applied later.
    val keystoreFile = rootProject.file("keystore.properties")
    if (keystoreFile.exists()) {
        val keystore = Properties()
        keystoreFile.inputStream().use { keystore.load(it) }
        signingConfigs.create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":stereo-viewer"))
    // Interfaces supplied by the Android XR system at runtime; needed so R8 keeps lambdas that implement them.
    compileOnly(project(":xr-extensions-stub"))
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.media3:media3-datasource-okhttp:1.10.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.hierynomus:smbj:0.14.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    testImplementation("junit:junit:4.13.2")
}
