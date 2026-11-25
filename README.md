# XR Image Viewer

Galaxy XR와 XREAL Project Aura를 대상으로 2D·좌우 분할(SBS) 사진과 영상을 보고, 사진 두 장을 SBS JPEG 한 장으로 만드는 Android 앱입니다.

## 실행

Android SDK 36, JDK 17과 Gradle Wrapper가 필요합니다. SDK 경로는 각 개발 환경의 `local.properties` 또는 `ANDROID_HOME`에 지정합니다.

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :stereo-viewer:testDebugUnitTest :app:lintDebug
```

디버그 APK는 `app/build/outputs/apk/debug/app-debug.apk`에 생성됩니다.

## 사진·영상 보기

- **사진 앱에서 열기**에서 Android Photo Picker로 사진이나 영상을 선택합니다. 기기에서 Google Photos를 Photo Picker의 클라우드 미디어 공급자로 설정하면 그 계정의 항목도 선택할 수 있습니다. 공급자 지원과 설정은 기기에 따라 다릅니다. 앱은 Google Photos 계정이나 Library API에 직접 연결하지 않습니다. [Android Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker) · [Google Photos API 변경 사항](https://developers.google.com/photos/support/updates)
- **파일 열기**에서 Downloads, 외장 저장소, 또는 설치된 문서 공급자가 노출하는 NAS 파일을 엽니다.
- **NAS 열기**에서 시스템이 신뢰하는 TLS 인증서를 사용하는 HTTPS WebDAV 폴더 주소와 필요시 읽기 권한이 있는 계정을 입력합니다. 폴더를 읽고 사진을 열거나 동영상을 스트리밍합니다. 영상 탐색은 서버의 HTTP Range 지원과 영상 파일에 따라 달라집니다. 자격 증명은 메모리에만 유지하며, 기존 NAS 미러나 동기화 설정에는 손대지 않습니다.
- 일반 미디어는 **2D**, 좌우 각 영상이 정상 비율로 저장된 스테레오 파일은 **SBS Full**, 각 영상이 가로로 반폭 압축된 파일은 **SBS Half**를 선택합니다. 패널에서는 SBS의 왼쪽 눈을 미리 보고, **공간 보기**는 XR이 가능할 때 Full Space로 전환합니다. 사진의 좌우 눈은 뷰어에서 바꿀 수 있습니다. 영상은 왼쪽 눈이 먼저 인코딩된 SBS를 사용합니다. 재생 가능 코덱은 Android 기기의 지원 범위에 따릅니다. [Android XR 공간 영상](https://developer.android.com/develop/xr/jetpack-xr-sdk/add-spatial-video)

## SBS JPEG 만들기

1. **SBS 사진 만들기**에서 왼쪽과 오른쪽 원본을 각각 선택합니다. Photo Picker와 파일 공급자를 모두 사용할 수 있습니다.
2. 가로·세로 슬라이더로 오른쪽 사진을 이동한 뒤 필요하면 **좌우 바꾸기**를 누릅니다. 앱은 EXIF 회전을 적용하고 두 사진이 공통으로 포함하는 영역을 자릅니다.
3. **JPEG 저장**에서 저장 위치를 선택한 뒤 **저장본 열기**를 누르면 SBS Full로 확인할 수 있습니다.

원본은 최대 변 2,048px 이내로 디코딩합니다. 픽셀 단위 평행 이동만 제공하므로 카메라 회전·초점 거리·원근이 다른 두 원본은 자동 보정하지 않습니다. 서로 크기가 다른 원본은 동일한 픽셀 배율에서 공통 영역을 사용합니다.

## 호스트 앱에 통합

`:stereo-viewer`의 `StereoPresenter`에 호스트가 관리하는 Jetpack XR `Session`, 부모 `Entity`, 부모 기준 `Pose`를 전달합니다. 호스트는 UI 스레드에서 공간 표시 권한을 확인하고, 필요하면 Full Space를 요청합니다. `showImage`는 디코딩한 비트맵을, `showVideo`는 재생 중인 Media3 `Player`를 받습니다. 기존 영상 출력에서 분리한 뒤 공간 출력에 연결하고, 공간 모드 해제나 부모 제거 전에 `close()`를 호출한 후 패널 출력을 다시 연결합니다. 라이브러리는 호스트의 세션·Full Space·플레이어 수명주기를 관리하지 않습니다.

SceneCore 1.0.0-beta01, Media3 1.10.0, Kotlin 2.0.21, AGP 8.13.2를 사용합니다. 라이브러리 minSdk는 24이며 `StereoImages.decode`에는 API 28 이상이 필요합니다. 앱 minSdk는 29입니다. Quest_HUD 병합 통합은 별도 검증이 필요합니다.

[구현 계획 및 검토](docs/PLAN.md) · [의존성과 라이선스](docs/LICENSES.md)
