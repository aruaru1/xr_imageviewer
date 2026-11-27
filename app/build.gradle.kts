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
        versionCode = 13
        versionName = "0.6.3"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":stereo-viewer"))
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.media3:media3-datasource-okhttp:1.10.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.hierynomus:smbj:0.14.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    testImplementation("junit:junit:4.13.2")
}
