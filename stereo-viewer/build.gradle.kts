plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.stereoviewer"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    api("androidx.xr.scenecore:scenecore:1.0.0-beta01")
    api("androidx.media3:media3-exoplayer:1.10.0")
    testImplementation("junit:junit:4.13.2")
}
