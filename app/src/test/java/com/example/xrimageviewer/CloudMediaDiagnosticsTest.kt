package com.example.xrimageviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudMediaDiagnosticsTest {
    @Test
    fun reportListsEveryCheckWithoutAccountData() {
        val report = CloudMediaDiagnostics(
            device = "Samsung SM-I610",
            sdkInt = 34,
            pickerExtension = 12,
            photosApps = linkedMapOf("com.google.android.apps.photosxr" to "1.2.3", "com.google.android.apps.photos" to null),
            pickerSettingsResolves = false,
            pickerResolves = true,
        ).report("0.6.6")

        val lines = report.lines()
        assertEquals("XR Image Viewer 0.6.6 · 클라우드 미디어 진단", lines[0])
        assertTrue("기기: Samsung SM-I610" in lines)
        assertTrue("Android SDK: 34" in lines)
        assertTrue("사진 선택기 확장 버전(R): 12" in lines)
        assertTrue("com.google.android.apps.photosxr: 1.2.3" in lines)
        assertTrue("com.google.android.apps.photos: 설치 안 됨" in lines)
        assertTrue("사진 선택기 설정 화면(ACTION_PICK_IMAGES_SETTINGS): 없음" in lines)
        assertEquals("시스템 사진 선택기(ACTION_PICK_IMAGES): 있음", lines.last())
    }

    @Test
    fun missingExtensionIsShownAsNone() {
        val report = CloudMediaDiagnostics("x y", 29, null, emptyMap(), false, false).report("0.6.6")
        assertTrue("사진 선택기 확장 버전(R): 없음" in report.lines())
    }
}
