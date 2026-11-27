# Android XR 이미지 뷰어 설계

헤드셋형·글라스형 Android XR 기기에서 같은 Android 앱으로 사진과 영상을 열고, SBS 자료를 눈별로 재생한다. 두 사진으로 만든 SBS JPEG도 같은 뷰어에서 다시 열 수 있다.

## 제품 범위

| 작업 | 구현 경로 | 수용 기준 |
| --- | --- | --- |
| 기기에서 사진·영상 열기 | Android 사진 선택기와 문서 선택기 | 사용자가 고른 파일을 2D 또는 SBS로 볼 수 있다. |
| Google Photos에서 열기 | Android 사진 선택기의 클라우드 미디어 제공자 | 기기에서 Google Photos를 제공자로 설정할 수 있으면, 선택한 클라우드 항목이 열린다. |
| NAS에서 열기 | Android 문서 제공자 또는 HTTPS WebDAV | 이미 동기화된 폴더에서 사진을 열고, 영상 재생과 탐색이 가능하다. 실제 NAS의 인증 및 Range 지원은 기기에서 확인한다. |
| 기존 SBS 재생 | 2D, 전체 폭 SBS, 압축 폭 SBS 선택 | 전체 폭과 압축 폭에서 한쪽 눈 화면 비율이 유지되고 두 눈에 맞는 영상이 전달된다. |
| 사진 두 장을 SBS로 저장 | 독립적인 좌·우 선택, 이동 보정, 공통 영역 잘라내기, JPEG 내보내기 | 방향이 반영된 두 사진을 사용자가 맞춰 저장할 수 있다. 파일을 다시 열면 좌·우 순서가 유지된다. |

Google Photos의 Library API는 앱이 만든 항목으로 범위가 제한된다. 앱 내에서 계정 전체를 자동 목록화하는 방식은 공식 API 범위를 벗어난다. Android 사진 선택기는 플랫폼에서 제공하는 계정과 항목을 보여 준다. 독립적인 Google Photos Picker API를 도입할 경우에는 사용자 OAuth, 선택 세션, 만료되는 다운로드 주소와 계정 검증이 추가로 필요하다. [Google Photos API 변경](https://developers.google.com/photos/support/updates) · [Android 사진 선택기](https://developer.android.com/training/data-storage/shared/photo-picker)

## 앱 구성

- `:app`이 화면, Android 선택기와 URI 접근 권한, NAS 사용자 입력, 재생 UI, XR 세션과 Full Space 전환을 소유한다.
- `:stereo-viewer`가 SBS 비율 계산, 픽셀 합성, 장면 표면 렌더링을 담당한다. 호출자가 `Session`, 부모 `Entity`, 배치할 `Pose`를 전달한다. 뷰어는 자신의 표면, 플레이어 리스너, 영상 출력 연결을 정리한다. 호스트는 세션과 플레이어를 소유한다.
- 사진은 방향을 반영해 크기를 제한하여 디코딩하고 사진 전용 표면에 그린다. 영상은 Media3 디코더에서 영상 전용 표면으로 전달한다. Android XR 합성기가 SBS를 좌·우로 나눈다. [SurfaceEntity API](https://developer.android.com/reference/androidx/xr/scenecore/SurfaceEntity) · [Android XR 영상 가이드](https://developer.android.com/develop/xr/jetpack-xr-sdk/add-spatial-video)
- WebDAV는 설정한 HTTPS 폴더 아래의 항목을 읽는다. 플랫폼이 신뢰하는 TLS 인증서가 필요하다. 계정 정보는 실행 중에만 사용하고 리디렉션을 따르지 않는다. 폴더 탐색은 `PROPFIND`, 미디어 읽기는 `GET`, 영상 구간 요청은 Media3의 OkHttp 데이터 소스를 사용한다. 동기화 작업의 실행과 일정은 현재 NAS에서 관리한다.

## Quest_HUD 편입 경로

현재 `Quest_HUD`는 Kotlin 2.0.21, AGP 8.13.2, JDK 17, compile SDK 36과 SceneCore 1.0.0-beta01을 사용하는 Android 앱이며 `:spatial-reader`를 Android 라이브러리로 관리한다. 뷰어 모듈은 같은 도구 체인과 최소 SDK 24에 맞추고, 사진 디코딩에는 SDK 28 이상이 필요함을 API에 표시한다. 독립 앱은 Android 10 이상을 기준으로 한다. 편입 시 `Quest_HUD`에서 미디어를 선택한 다음 기존 XR 세션과 원하는 부모 노드를 뷰어에 전달하고, 실제 호스트 빌드와 세션 전환을 검증한다.

## 아스트라 설계와 Claude Fable 검토

아스트라가 플랫폼과 재생 구조, 공급자 접근 방식, 테스트 범위를 설계했다. Claude Fable 5.2 (`claude-fable-5-2`)가 코딩 전에 설계를 검토했다. Sol이 구현을 맡았다.

| 검토 항목 | 채택한 결정 |
| --- | --- |
| SceneCore 버전이 호스트에 미치는 영향 | `Quest_HUD`와 맞는 beta01을 고정하고, 실제 API를 컴파일로 확인한다. |
| 정지 이미지와 영상의 표면 전환 | 사진과 영상에 별도 표면을 만들고 교체 전에 기존 출력을 해제한다. Canvas용 버퍼 크기는 SceneCore API로 지정한다. |
| 사진의 시차와 메모리 | 방향 보정 후 공통 영역을 계산한다. 수평·수직 이동을 사용자 조절로 제공하고 디코딩과 합성 크기를 제한한다. |
| 파일 선택 UI와 접근 권한 | 취소와 열기 실패를 처리하고, 사진 선택기 또는 시스템 문서 제공자가 허용한 항목을 연다. |
| NAS 인증과 연결 범위 | Fable은 실서버 확인 후 직접 연결을 추가하자고 제안했다. 폴더 탐색 요청을 충족하기 위해 읽기 전용 HTTPS WebDAV를 포함하고, 실제 NAS 연결은 별도로 확인한다. |

## 검증 순서

1. 좌·우 표시가 다른 합성 자료로 SBS 화면 비율, 두 사진 합성, 위치 보정, 저장 결과를 검증한다.
2. WebDAV 응답에서 바로 아래 항목만 선택하고 외부 주소와 루트 밖 경로가 제외되는지 테스트한다.
3. 로컬 Gradle 테스트, lint와 APK 빌드를 실행한다. XR 에뮬레이터에서 파일 열기와 2D 미리보기, XR 기능이 제공되는 경우 Full Space 전환을 확인한다.
4. 실기기에서는 헤드셋형·글라스형 Android XR 실기기 각각에서 좌·우 분리, 화면 비율과 편안함, 영상 재생·탐색을 확인한다. Google Photos 실계정과 실제 NAS 접속도 각각 확인한다.
