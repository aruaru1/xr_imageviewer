# 라이브러리와 라이선스

앱은 Android 플랫폼 그래픽, Jetpack XR, Media3와 OkHttp를 사용한다. 디버그 APK에는 오픈소스 고지와 ARCore에 적용되는 Google 약관 안내가 포함된다.

| 채택 라이브러리 | 이 앱에서의 역할 | 라이선스와 배포 조건 |
| --- | --- | --- |
| AndroidX Activity 1.9.3, Lifecycle 2.8.7 | 시스템 파일 선택과 Activity 수명주기 | Apache-2.0. [AndroidX 소스](https://android.googlesource.com/platform/frameworks/support/) |
| Jetpack XR SceneCore 및 Runtime 1.0.0-beta01 | XR 장면, SBS 합성 | Apache-2.0. 전이 의존성인 Impress 바이너리도 Apache-2.0이다. [SceneCore](https://developer.android.com/jetpack/androidx/releases/xr-scenecore) · [Impress Maven 메타데이터](https://dl.google.com/dl/android/maven2/com/google/ar/impress/1.0.0-beta01/impress-1.0.0-beta01.pom) |
| Google ARCore SDK 1.53.0 | SceneCore가 가져오는 런타임 바이너리 | ARCore 추가 서비스 약관이 적용된다. 앱 내에 ARCore 포함 사실과 Google 서비스 약관·개인정보처리방침을 고지한다. [SDK 라이선스](https://github.com/google-ar/arcore-android-sdk/blob/main/LICENSE) · [ARCore 약관](https://developers.google.com/ar/develop/terms) |
| Media3 1.10.0 | Android 디코더를 통한 재생, NAS 영상 요청 | Apache-2.0. [Media3 라이선스](https://github.com/androidx/media/blob/release/LICENSE) |
| OkHttp 4.12.0, Okio 3.6.0 | HTTPS WebDAV와 영상 데이터 읽기 | Apache-2.0. OkHttp에 포함된 Public Suffix List 데이터는 MPL-2.0이며 고지와 원본 위치를 함께 유지한다. [OkHttp 라이선스](https://github.com/square/okhttp/blob/parent-4.12.0/LICENSE.txt) · [Okio 라이선스](https://github.com/square/okio/blob/parent-3.6.0/LICENSE.txt) · [Public Suffix List](https://publicsuffix.org/list/) |

## 검토한 대안

- **OpenCV 4.x**는 Apache-2.0이다. 특징점으로 자동 정렬하는 기능이 필요해지면 검토할 수 있다. 현재 합성과 방향 보정에는 Android 그래픽과 ImageDecoder를 사용한다. [OpenCV 라이선스](https://github.com/opencv/opencv/blob/4.x/LICENSE)
- **OpenXR SDK**의 주 라이선스는 Apache-2.0이며 일부 헤더·로더 파일은 MIT와 이중 라이선스다. 현재는 SceneCore로 런타임 장면을 관리해 별도 네이티브 렌더러가 필요 없다. [OpenXR SDK 라이선스 안내](https://github.com/KhronosGroup/OpenXR-SDK/blob/main/COPYING.adoc)
- **FFmpeg**는 기본적으로 LGPL 2.1 이상이며 빌드 옵션과 포함 모듈에 따라 GPL이 적용된다. 앱은 Android 플랫폼 디코더를 사용하므로 FFmpeg를 APK에 포함하지 않는다. [FFmpeg 공식 라이선스 안내](https://ffmpeg.org/legal.html)

로컬 테스트에서 사용하는 JUnit 4.13.2는 EPL-1.0이며 APK의 런타임 의존성에 포함되지 않는다. [JUnit 4 라이선스](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt)
