# 라이브러리와 라이선스

앱은 Android 플랫폼 그래픽, Jetpack XR, Media3와 OkHttp를 사용한다. 디버그 APK에는 오픈소스 고지와 ARCore에 적용되는 Google 약관 안내가 포함된다.

| 채택 라이브러리 | 이 앱에서의 역할 | 라이선스와 배포 조건 |
| --- | --- | --- |
| AndroidX Activity 1.9.3, Lifecycle 2.8.7 | 시스템 파일 선택과 Activity 수명주기 | Apache-2.0. [AndroidX 소스](https://android.googlesource.com/platform/frameworks/support/) |
| Jetpack XR SceneCore 및 Runtime 1.0.0-beta01 | XR 장면, SBS 합성 | Apache-2.0. 전이 의존성인 Impress 바이너리도 Apache-2.0이다. [SceneCore](https://developer.android.com/jetpack/androidx/releases/xr-scenecore) · [Impress Maven 메타데이터](https://dl.google.com/dl/android/maven2/com/google/ar/impress/1.0.0-beta01/impress-1.0.0-beta01.pom) |
| Google ARCore SDK 1.53.0 | SceneCore가 가져오는 런타임 바이너리 | ARCore 추가 서비스 약관이 적용된다. 앱 내에 ARCore 포함 사실과 Google 서비스 약관·개인정보처리방침을 고지한다. [SDK 라이선스](https://github.com/google-ar/arcore-android-sdk/blob/main/LICENSE) · [ARCore 약관](https://developers.google.com/ar/develop/terms) |
| Google Play services Auth 22.0.0 | SBS 원본 가져오기에서 Google 계정 선택과 OAuth 승인 | Google Play 서비스 SDK와 Google Photos API 약관 및 데이터 정책을 적용한다. AAR의 제3자 라이선스 자료를 포함한다. [SDK 안내](https://developers.google.com/android/guides/setup) · [Google APIs 약관](https://developers.google.com/terms) · [Photos 데이터 정책](https://developers.google.com/photos/support/api-policy) |
| Media3 1.10.0 | Android 디코더를 통한 재생, NAS 영상 요청 | Apache-2.0. [Media3 라이선스](https://github.com/androidx/media/blob/release/LICENSE) |
| OkHttp 4.12.0, Okio 3.6.0 | HTTPS WebDAV와 영상 데이터 읽기 | Apache-2.0. OkHttp에 포함된 Public Suffix List 데이터는 MPL-2.0이며 고지와 원본 위치를 함께 유지한다. [OkHttp 라이선스](https://github.com/square/okhttp/blob/parent-4.12.0/LICENSE.txt) · [Okio 라이선스](https://github.com/square/okio/blob/parent-3.6.0/LICENSE.txt) · [Public Suffix List](https://publicsuffix.org/list/) |
| Guava 33.3.1-android, failureaccess 1.0.2, Error Prone annotations 2.30.0, JSpecify 1.0.0 | Jetpack XR·Media3의 전이 의존성 | Apache-2.0. 앱 내 고지에 이름과 버전을 적고 라이선스 전문을 포함한다. |
| Kotlin 표준 라이브러리, kotlinx.coroutines | 언어 런타임, 비동기 처리 | Apache-2.0 |
| Google Play services (auth, auth-base, auth-api-phone, base, basement, fido, tasks) | Google 계정 승인 | Android SDK·Google APIs 약관. AAR의 제3자 고지 전문을 `licenses/GOOGLE_PLAY_SERVICES_AUTH_NOTICES.txt`로 포함한다. || SMBJ 0.14.0, asn-one 0.6.0 | SMB2/3 공유 연결과 파일 읽기 | Apache-2.0. [SMBJ Maven 메타데이터](https://repo.maven.apache.org/maven2/com/hierynomus/smbj/0.14.0/smbj-0.14.0.pom) · [asn-one Maven 메타데이터](https://repo.maven.apache.org/maven2/com/hierynomus/asn-one/0.6.0/asn-one-0.6.0.pom) |
| Bouncy Castle Java 1.87 | SMBJ 암호 연산 | MIT 방식의 Bouncy Castle Licence. 해당 버전의 전문을 APK에 포함한다. [릴리스 라이선스](https://github.com/bcgit/bc-java/blob/r1rv87/LICENSE.html) |
| Material Symbols (Rounded) | 앱 화면의 아이콘. 필요한 41개만 `res/drawable/ic_*.xml` 벡터로 변환해 포함 | Apache-2.0. 각 파일 머리에 출처를 적었다. [저장소](https://github.com/google/material-design-icons) · [라이선스](https://github.com/google/material-design-icons/blob/master/LICENSE) |
| SLF4J 2.0.9, MBassador 1.3.0 | SMBJ 로깅 API와 이벤트 전달 | MIT. 각 저작권과 전문을 APK에 포함한다. [SLF4J 라이선스](https://github.com/qos-ch/slf4j/blob/v_2.0.9/LICENSE.txt) · [MBassador 라이선스](https://github.com/bennidi/mbassador/blob/master/LICENSE) |

## 유료·비공개 배포 기준 점검 (0.6.5)

- `debugRuntimeClasspath` 전체(155개 좌표)를 확인했다. **GPL·LGPL·CDDL 라이선스 구성 요소는 없다.** DLNA는 직접 작성한 HTTP·XML 코드이고, SMB는 Apache-2.0인 SMBJ와 MIT·Bouncy Castle 라이선스 의존성만 쓴다.
- Apache-2.0: 라이선스 사본과 고지 제공 의무 → 앱의 `오픈소스 및 라이선스` 화면에서 이름·버전과 전문(Apache, MIT, Bouncy Castle, MPL, Google Play services 고지)을 열어 볼 수 있다.
- MPL-2.0(OkHttp의 Public Suffix List 데이터): 수정하지 않았으며 원본 위치를 고지한다.
- 의존성을 추가하면 이 표와 `app/src/main/assets/THIRD_PARTY_NOTICES.txt`를 함께 고친다.

## 검토한 대안

- **OpenCV 4.x**는 Apache-2.0이다. 특징점으로 자동 정렬하는 기능이 필요해지면 검토할 수 있다. 현재 합성과 방향 보정에는 Android 그래픽과 ImageDecoder를 사용한다. [OpenCV 라이선스](https://github.com/opencv/opencv/blob/4.x/LICENSE)
- **OpenXR SDK**의 주 라이선스는 Apache-2.0이며 일부 헤더·로더 파일은 MIT와 이중 라이선스다. 현재는 SceneCore로 런타임 장면을 관리해 별도 네이티브 렌더러가 필요 없다. [OpenXR SDK 라이선스 안내](https://github.com/KhronosGroup/OpenXR-SDK/blob/main/COPYING.adoc)
- **FFmpeg**는 기본적으로 LGPL 2.1 이상이며 빌드 옵션과 포함 모듈에 따라 GPL이 적용된다. 앱은 Android 플랫폼 디코더를 사용하므로 FFmpeg를 APK에 포함하지 않는다. [FFmpeg 공식 라이선스 안내](https://ffmpeg.org/legal.html)

로컬 테스트에서 사용하는 JUnit 4.13.2는 EPL-1.0이며 APK의 런타임 의존성에 포함되지 않는다. [JUnit 4 라이선스](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt)
