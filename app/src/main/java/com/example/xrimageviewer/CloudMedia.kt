package com.example.xrimageviewer

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.ext.SdkExtensions
import android.provider.MediaStore

/** Google Photos packages: the phone/tablet app and the Android XR app. */
internal val GOOGLE_PHOTOS_PACKAGES = listOf("com.google.android.apps.photosxr", "com.google.android.apps.photos")

/**
 * What this device offers for showing Google Photos cloud media in the system photo picker. The cloud media
 * settings screen belongs to the system photo picker and only exists where the picker supports a cloud
 * provider, so some devices (for example some Android XR devices) have no screen to open.
 */
internal data class CloudMediaDiagnostics(
    val device: String,
    val sdkInt: Int,
    val pickerExtension: Int?,
    val photosApps: Map<String, String?>,
    val pickerSettingsResolves: Boolean,
    val pickerResolves: Boolean,
) {
    /** Plain text the user can copy and send. Contains no account or media information. */
    fun report(appVersion: String, extra: List<String> = emptyList()): String = buildString {
        appendLine("XR Image Viewer $appVersion · 클라우드 미디어 진단")
        appendLine("기기: $device")
        appendLine("Android SDK: $sdkInt")
        appendLine("사진 선택기 확장 버전(R): ${pickerExtension ?: "없음"}")
        photosApps.forEach { (pkg, version) -> appendLine("$pkg: ${version ?: "설치 안 됨"}") }
        appendLine("사진 선택기 설정 화면(ACTION_PICK_IMAGES_SETTINGS): ${if (pickerSettingsResolves) "있음" else "없음"}")
        append("시스템 사진 선택기(ACTION_PICK_IMAGES): ${if (pickerResolves) "있음" else "없음"}")
        extra.forEach { append('\n').append(it) }
    }

    companion object {
        fun collect(context: Context): CloudMediaDiagnostics {
            val pm = context.packageManager
            fun resolves(action: String) = Intent(action).resolveActivity(pm) != null
            fun versionOf(pkg: String): String? = try {
                pm.getPackageInfo(pkg, 0).versionName ?: "설치됨"
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
            val extension = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R)
            } else null
            // Both actions are compile-time string constants, so checking them is safe on any SDK level.
            @Suppress("InlinedApi") val pickImages = resolves(MediaStore.ACTION_PICK_IMAGES)
            @Suppress("InlinedApi") val settings = resolves(MediaStore.ACTION_PICK_IMAGES_SETTINGS)
            return CloudMediaDiagnostics(
                device = "${Build.MANUFACTURER} ${Build.MODEL}",
                sdkInt = Build.VERSION.SDK_INT,
                pickerExtension = extension,
                photosApps = GOOGLE_PHOTOS_PACKAGES.associateWith(::versionOf),
                pickerSettingsResolves = settings,
                pickerResolves = pickImages,
            )
        }
    }
}
