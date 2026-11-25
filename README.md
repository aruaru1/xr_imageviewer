# XR Image Viewer

Galaxy XR와 XREAL Project Aura를 대상으로 2D·좌우 분할(SBS)·상하 분할(TB)·VR180/360 사진과 영상을 보고, 사진 두 장을 SBS JPEG 한 장으로 만드는 Android 앱입니다.

## 실행

Android SDK 36, JDK 17과 Gradle Wrapper가 필요합니다. SDK 경로는 각 개발 환경의 `local.properties` 또는 `ANDROID_HOME`에 지정합니다.

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :stereo-viewer:testDebugUnitTest :app:lintDebug
```

디버그 APK는 `app/build/outputs/apk/debug/app-debug.apk`에 생성됩니다.

## 사진·영상 보기

- **기기 사진 선택기**는 Android Photo Picker를 엽니다. **Google 포토 → 클라우드 미디어 설정**에서 Google 포토를 공급자로 고른 뒤 **기기 사진 선택기**를 다시 열면, 해당 기기가 제공하는 범위에서 백업된 사진과 영상을 선택할 수 있습니다. [Android Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker) · [Google 포토 클라우드 미디어 설정](https://support.google.com/photos/answer/14442861)
- **Google 포토 → Google 포토 앱 열기**에서 기기의 Google 포토를 엽니다. Google 포토가 Android 앱 간 공유를 제공하는 기기에서는 사진이나 영상의 **공유 → XR Image Viewer**로 현재 항목을 엽니다. Android XR의 공유 메뉴는 기기에 따라 다릅니다. NAS에 동기화된 항목은 기존 WebDAV·SMB·DLNA 경로에서도 열 수 있습니다. [Android XR의 Google 포토](https://support.google.com/android-xr/answer/16667814)
- **파일 열기**에서 Downloads, 외장 저장소, 또는 설치된 문서 공급자가 노출하는 NAS 파일을 엽니다.
- **WebDAV**에서 시스템이 신뢰하는 TLS 인증서를 사용하는 HTTPS WebDAV 폴더 주소와 필요시 읽기 권한이 있는 계정을 입력합니다. 폴더를 읽고 사진을 열거나 동영상을 스트리밍합니다. 영상 탐색은 서버의 HTTP Range 지원과 영상 파일에 따라 달라집니다. 자격 증명은 메모리에만 유지하며, 기존 NAS 미러나 동기화 설정에는 손대지 않습니다.
- **SMB·DLNA**는 사용자가 입력한 서버의 폴더를 읽고 미디어를 엽니다. 관리자가 제공한 SMB2/3 서버·공유명 또는 로컬 네트워크의 UPnP 장치 설명 URL을 입력합니다. 자동 서버 발견과 원격 쓰기 기능은 범위에 포함하지 않았습니다.
- **갤러리**에서 문서 공급자의 폴더나 여러 항목을 선택해 순서대로 봅니다. 이미지 뒤에는 타이머, 영상 뒤에는 재생 완료로 넘어가는 슬라이드쇼를 제공합니다. 즐겨찾기와 최근 항목을 다시 열려면 지속 권한을 가진 파일 또는 폴더를 선택합니다. 사진 선택기로 받은 일부 항목은 현재 세션에서만 열립니다. ZIP과 배경 음악은 사용자가 선택한 로컬 파일을 사용합니다.

## 투영과 눈 배치

**투영**에서 평면·VR180·VR360을, **눈 배치**에서 2D·SBS Full/Half·상하 Full/Half를 각각 선택합니다. 일반 평면 소스의 Full은 눈별 그림이 정상 비율로 저장된 파일이고, Half는 SBS의 가로 또는 상하 분할의 세로가 압축된 파일입니다. VR180·VR360은 정방형 투영 소스를 사용합니다. **공간 보기**는 Full Space에서 구·반구 또는 평면 화면을 표시하고, 패널에서는 한쪽 눈을 보여 줍니다. 사진은 눈 순서를 바꿀 수 있습니다. 영상은 좌안이 먼저인 SBS 또는 좌안이 위인 상하 영상 형식을 지원합니다. [Android XR 공간 영상](https://developer.android.com/develop/xr/jetpack-xr-sdk/add-spatial-video)

자동 선택은 명시적인 파일명 토큰(예: `_VR180_SBS`, `_VR360_TB`, `_HSBS`, `_HTB`), 영상의 인식 가능한 스테레오 트랙 정보, JPEG의 전체 GPano 좌표, JPS와 일반적인 두 프레임 MPF MPO를 사용합니다. 불완전한 GPano 및 인식되지 않는 MPO는 첫 이미지 표시로 돌아갑니다. 수동 선택을 하면 다음 미디어에서도 유지되고, 다시 **자동**을 선택하면 파일별 판단을 적용합니다. 렌즈 보정이 필요한 어안 원본, 다중 뷰 하드웨어 코덱, 전용 카메라 원본의 자동 변환은 제공 범위에 포함하지 않았습니다.

**재생 옵션**에서 속도·음소거·영상 반복·자막을 설정합니다. 기기에 저장된 영상의 재생 위치를 기억합니다. 슬라이드쇼 중에는 영상이 끝나면 다음 항목으로 이동합니다. 자막은 화면의 제어 패널에 표시되며 로컬 영상에서는 SRT 또는 WebVTT 파일을 직접 선택할 수 있습니다. 공간 사진·영상에서 **중심 맞추기**를 눌러 VR180/360의 정면을 현재 머리 방향에 맞출 수 있습니다.

## SBS JPEG 만들기

1. **SBS 사진 만들기**에서 왼쪽과 오른쪽 원본을 각각 선택합니다. 시스템 사진 선택기와 파일 공급자를 사용할 수 있습니다. **Google 계정에서 선택**은 Google Photos Picker에서 원본 사진 한 장을 선택해 해당 눈에 넣습니다.
2. 두 장을 열면 자동 정렬이 공통 특징을 찾아 세로 이동과 작은 회전·배율 차이를 보정합니다. 가로 기준점을 옮기면서 피사체 사이의 상대적인 가로 시차를 유지합니다. 대응 관계가 불확실하면 기존 보정값을 유지합니다.
3. **입체 미리보기**로 저장 전에 확인합니다. 필요하면 **세부 조정**에서 가로 기준·세로 이동·회전·배율을 조정하거나 **좌우 바꾸기**를 누릅니다. 입체 미리보기는 XR Full Space에서 양쪽 눈에 각각 표시되고, 일반 패널에서는 한쪽 눈을 표시합니다.
4. **JPEG 저장**에서 저장 위치를 선택합니다. **저장본 열기**로 동일한 보정이 적용된 SBS Full을 확인할 수 있습니다.

원본은 EXIF 회전을 적용해 최대 변 2,048px 이내로 디코딩하고, 두 사진에서 유효한 공통 영역만 사용합니다. 카메라 이동 거리가 달라도 공통 특징이 충분하면 정렬할 수 있습니다. 실제 이동 거리는 사진 두 장만으로 확정하기 어렵고, 편안한 깊이는 입체 미리보기에서 확인할 수 있습니다. 큰 원근 차이, 피사체 움직임, 겹치는 영역이 적은 사진은 자동 정렬이 어려울 수 있습니다.

SBS 편집 화면의 **테마**에서 시스템 설정, 라이트, 다크를 선택합니다. 테마를 바꿔도 사진과 조정값은 유지되며, 선택한 테마는 다음 실행에서도 적용됩니다.

### Google 포토 계정 선택 준비

Google Cloud에 **Google Photos Picker API**를 활성화하고, OAuth에 패키지 `com.example.xrimageviewer`와 설치할 APK의 서명 인증서 SHA-1을 Android 클라이언트로 등록합니다. 테스트 상태에서는 사용할 Google 계정을 테스트 사용자로 추가해야 합니다. APK 서명이 바뀌면 해당 SHA-1도 등록합니다. [Google Photos API 앱 설정](https://developers.google.com/photos/overview/configure-your-app) · [Android 데이터 액세스 승인](https://developer.android.com/identity/authorization)

Google Photos Picker는 SBS 변환 목적으로 직접 선택한 사진만 읽습니다. 앱은 토큰과 가져온 원본을 메모리에서만 사용하며, **JPEG 저장**으로 요청한 합성본은 선택한 저장 위치에 남습니다. 편집기를 닫으면 가져온 원본은 편집 세션에서 해제됩니다. 저장된 합성본은 저장한 폴더에서 삭제할 수 있고, 이전에 승인한 Google 권한은 Google 계정의 연결된 앱에서 철회할 수 있습니다. Photos API에서 받은 정보는 Google의 제한적 사용 요건을 따릅니다. [Google Photos API 데이터 정책](https://developers.google.com/photos/support/api-policy) · [Google 계정 연결 관리](https://myaccount.google.com/connections)

## 호스트 앱에 통합

`:stereo-viewer`의 `StereoPresenter`에 호스트가 관리하는 Jetpack XR `Session`, 부모 `Entity`, 부모 기준 `Pose`를 전달합니다. 호스트는 UI 스레드에서 공간 표시 권한을 확인하고, 필요하면 Full Space를 요청합니다. `showImage`는 디코딩한 비트맵을, `showVideo`는 재생 중인 Media3 `Player`를 받습니다. 기존 영상 출력에서 분리한 뒤 공간 출력에 연결하고, 공간 모드 해제나 부모 제거 전에 `close()`를 호출한 후 패널 출력을 다시 연결합니다. 라이브러리는 호스트의 세션·Full Space·플레이어 수명주기를 관리하지 않습니다.

SceneCore 1.0.0-beta01, Media3 1.10.0, Kotlin 2.0.21, AGP 8.13.2를 사용합니다. 라이브러리 minSdk는 24이며 `StereoImages.decode`에는 API 28 이상이 필요합니다. 앱 minSdk는 29입니다. Quest_HUD 병합 통합은 별도 검증이 필요합니다.

[뷰어 구조와 화면 재설계](docs/VIEWER_REDESIGN.md) · [immerGallery 기능 비교](docs/IMMERGALLERY.md) · [초기 구현 계획](docs/PLAN.md) · [의존성과 라이선스](docs/LICENSES.md)
