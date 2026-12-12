# XR Image Viewer 인수인계

Claude가 이후 개발과 검증을 주도한다. **첫 작업은 헤드셋형·글라스형 Android XR 실기기에서 Google 포토의 클라우드 접근을 확인하고, Fable이 찾은 재생·편집 오류를 그다음 수정하는 것**이다. 현재 기준은 2026-11-28 `main`의 **0.6.5** 앱 코드다(PR #9–#16 병합). 0.5.3 이후 수정과 디자인·테마·따라오기·Play 준비 변경은 모두 실기기 확인이 남아 있다.

## 시작

- 비공개 저장소는 [aruaru1/xr_imageviewer](https://github.com/aruaru1/xr_imageviewer)다. 앱 기준 커밋은 `1d741cfa96a222b65ad34e2076c95d038c4800e2`(PR #16 병합)다. 0.5.2 기준이던 커밋은 `3413bcbec30ac262944f6eeec56edd05d1f5ab0b`다. 새 작업 전에 `git status --short --branch`, `git remote -v`, `git worktree list`로 현재 변경과 기준을 확인한다.
- Windows 공통 지침은 상위 프로젝트 폴더의 `AGENTS.md`를 확인한다. 기능 변경은 `codex/*` 브랜치와 비공개 PR로 진행한다. 영향 범위만 로컬에서 검증한 뒤 `main`에 병합한다. 기기 설치와 외부 배포는 해당 대상과 버전을 구분한다.
- 사용자가 관리하는 실제 NAS 주소·자격 증명, Google 계정과 토큰, 서명 키, 로컬 검증 사진은 저장소에 올리지 않는다. 작업 기록과 APK는 로컬 `.planning/`, `review-local/`에 두고 필요한 소스만 스테이징한다.

## 현재 제품과 소유 경계

| 작업 | 먼저 읽을 코드 |
| --- | --- |
| 앱 수명주기, 소스 선택, 재생 상태, XR 전환 | `app/src/main/java/com/example/xrimageviewer/`의 `MainActivity.kt`, `ViewerChrome.kt`, `ViewerOutput.kt` |
| 두 사진 편집, 동일한 보정으로 미리보기·JPEG 생성 | 앱의 `PairEditor.kt`, `PairPhotos.kt`, 라이브러리의 `StereoImages.kt`, `StereoAlignment.kt`, `StereoAlignmentCrop.kt` |
| 갤러리 및 NAS | 앱의 `GalleryController.kt`, `WebDav.kt`, `SmbNetworkShare.kt`, `DlnaNetworkShare.kt` |
| Google 포토 계정 선택 및 클라우드 파일 가져오기 | 앱의 `GooglePhotosPicker.kt`, `GooglePhotosUrls.kt`, `MainActivity.kt`의 사진 소스·공유 경로 |
| Quest_HUD 호스트 통합 | `:stereo-viewer`의 `StereoPresenter.kt`, `StereoLayout.kt`와 [README의 호스트 통합](README.md#호스트-앱에-통합) |

- Kotlin Android Views, Jetpack XR SceneCore, Media3 기반이다. 2D·SBS·상하 분할·VR180/360과 로컬·파일 공급자·WebDAV·SMB·DLNA를 제공한다. NAS 동기화는 사용자 운영 영역이며 뷰어는 미디어를 읽는다.
- SBS는 두 원본을 독립적으로 선택하고 작은 회전·배율 차이와 세로 위치를 자동 보정한다. 가로 시차의 상대적 차이를 보존한다. 실제 카메라 이동 거리나 개인별 최적 깊이는 사진만으로 결정하지 않는다. 자동 정렬이 불확실하면 세부 조정으로 이어진다.
- **스페이셜 데이라이트**가 사용자가 선택한 SBS 디자인이다. 사진 쌍을 크게 보여 주고 아래에 조작부를 둔다. 라이트·다크·시스템 테마는 사진, 레이아웃, 보정 상태를 유지하며 색상만 바꾼다. 같은 기기·같은 상태에서 비교한다.
- Quest_HUD는 향후 호스트 후보다. 앱의 `Activity`·계정·저장 UI와 라이브러리 경계를 유지한다. 호스트는 XR 세션과 출력 수명주기를 소유한다. Quest_HUD 통합은 아직 검증되지 않았다.

## Google 포토에서 먼저 검증할 것

0.5.1까지의 메뉴는 Android 사진 선택기였고, 클라우드 공급자가 연결되지 않은 기기에서는 로컬 미디어만 보였다는 사용자 제보가 있었다. 0.5.2부터 두 경로를 구분한다.

1. **감상용** — `미디어 열기 → Google 포토 → 클라우드 미디어 설정`에서 Google 포토를 공급자로 선택한다. `기기 사진 선택기`를 다시 열어 **기기에 내려받지 않은 백업 사진 한 장과 영상 한 개**가 표시·재생되는지 검사한다. 해당 기기가 Android 앱 공유를 제공하면 Google 포토의 `공유 → XR Image Viewer`도 확인한다. 공급자나 앱 공유 기능이 없는 경우 기기별 제한으로 기록한다. **기록(2026-11-28)**: XREAL Aura는 0.6.5에서 사진 선택기 클라우드 미디어 설정 화면이 열리지 않고 사진 선택기에 ⋮ 메뉴도 없다. Android XR 에뮬레이터(API 34)도 같다. 0.6.6부터는 안내 시트와 `보기 설정 → 기기 진단 정보`로 대체 경로를 안내한다. Aura의 공유 경로와 진단 결과는 확인 대기다. 0.6.7부터 Google 로그인 없이 공유로 SBS 원본을 넣을 수 있다: 편집기가 닫힌 상태에서 사진 2장을 공유하면 "SBS로 만들기"(첫 장 왼쪽), 편집 중 1장을 공유하면 "왼쪽/오른쪽 사진으로 사용", 2장이면 "원본으로 사용"을 묻는다(`ShareToSbs.kt`, `MainActivity.receiveSharedMedia`). OAuth 경로는 테스트 사용자로 등록된 계정만 된다(미등록 계정은 403 access_denied). **0.6.8(2026-11-28)**: OAuth 테스트 사용자 3명 등록 후 Aura에서 Google 포토 선택 성공. Picker는 여러 장(최대 50) 선택, `/autoclose`로 선택 창이 스스로 닫히고 앱이 세션을 자동 확인한다(`GooglePhotosPicker.kt`). 사본은 앱 캐시 `google-photos/`에만 두며 SBS용은 편집기 아래 "가져온 사진" 줄에서 탭으로 왼쪽→오른쪽에 넣는다(`PairEditor.setTray`). **0.6.9**: 가져온 사진은 사진 줄의 "기기에 저장"(감상 중이면 보기 설정 → 기기에 저장)으로 `Pictures/XR Image Viewer`에 남길 수 있다(`MediaSaver.kt`). 입체 미리보기(Full Space) 조작부에 크기·거리 막대와 세부 조정(오른쪽 사진을 왼쪽에 맞춤) 막대가 있고, 조정하면 같은 화면에 바로 다시 그린다(`PairEditor.adjustPanel`, `StereoPresenter.redraw`). **0.6.10**: "미디어 열기"와 "갤러리"를 하나의 "열기" 메뉴로 합쳤다(이 기기·클라우드·NAS·모음·슬라이드쇼·ZIP·만들기, `MainActivity.showSources`, `GalleryController.openItems` 등). 홈의 갤러리 타일은 "최근 본 항목"으로 바뀌었다. 공간 보기 사진은 두 손 벌리기로 사진 안 확대(최대 8배, 양쪽 눈 같은 영역), 한 손 끌기로 이동, 두 번 누르면 원래대로, 조작부 "확대" 막대가 대체 수단이다(`ZoomPan.kt`, `StereoPresenter onInput`). **0.6.11**: SBS 입체 미리보기에서도 두 손 확대·한 손 이동·두 번 눌러 원래대로가 동작한다(보기 전용, 정렬 값·저장 결과에 영향 없음). 사진 보기 상단 왼쪽 "‹ 뒤로"(편집 미리보기면 편집기로, 아니면 홈으로). 모든 막대는 56 dp 높이·28 dp 손잡이·−/+ 단계 버튼(`styleLarge`, `stepperRow`). "열기"의 사진 선택기와 파일을 "기기에서 열기"(파일 앱, 기본 사진·영상·ZIP)로 합치고 "미디어만 보기" 켜고 끄기를 옆에 둔다. **0.6.12**: 홈 화면 오른쪽 위 설정 버튼. 테마는 라이트·다크·글래스/다크·글래스/라이트(저장값 `GLASS`는 글래스/다크로 유지). 글래스/라이트는 밝은 유리(`GlassStyle.lightThemeTint`)와 어두운 글자로, 검은 사진 위에서도 대비 4.5:1 이상(`GlassContrastTest`). 테마 변경 시 −/+ 버튼·뒤로 버튼·가져온 사진 줄도 다시 칠하고, 알림은 토스트 대신 앱 상태 줄로 표시. **0.6.13**: 점검에서 나온 오류 10건 수정. Google 포토 사본은 가져올 때마다 새 폴더를 쓰고, 성공한 뒤에만 이전 사본을 지운다. 사본은 최근 항목·즐겨찾기에 저장하지 않는다. 일부 사진만 실패하면 성공한 사진은 전달하고 개수를 알린다(`GooglePhotosPicker.kt`). "기기에 저장"은 화면에 보이는 사진(`ViewerMedia.Photo.source`)을 저장한다. 기기에서 열기에서 고른 ZIP 여러 개와 사진은 한 목록으로 열린다(`openAll`). 앱은 패널 비율을 제한하지 않으며 시작 시 `SpatialWindow.setPreferredAspectRatio(NO_PREFERRED_ASPECT_RATIO)`로 명시한다. 사용자의 NAS 동기화본이 별도 감상 경로다.
2. **SBS 원본용** — `SBS 만들기 → 왼쪽/오른쪽 사진 열기 → Google 계정에서 선택`에서 하나씩 고른다. 선택한 계정과 동일한 계정으로 Google 포토 선택을 완료하고, 앱으로 돌아와 `선택 완료 확인`을 누른다. 좌·우 슬롯, 자동 정렬, Full Space 미리보기, JPEG 저장·재열기를 확인한다. 테스트 계정은 콘솔에서 확인한다.
3. **OAuth 장애 분리** — 전용 [Google Cloud 프로젝트](https://console.cloud.google.com/auth/overview?project=xr-image-viewer-20261126)에 Picker API, 테스트용 Android 클라이언트, 소유자가 지정한 테스트 사용자 한 명을 등록했다. 범위는 `photospicker.mediaitems.readonly`다. 새 APK에서 계정 선택 또는 승인 실패 시 먼저 패키지 `com.example.xrimageviewer`, APK 서명 인증서 SHA-1, 테스트 사용자, 앱의 테스트 상태를 대조한다. 새 서명 키를 사용하면 해당 인증서 SHA-1을 별도로 등록한다. OAuth는 사용자가 고른 **SBS 편집 원본**에 사용하며, 일반 감상 경로는 Android 클라우드 공급자·공유를 사용한다. 공개 전환이나 범위 확대는 별도 결정이다. [Google Photos API 데이터 정책](https://developers.google.com/photos/support/api-policy)

## 남은 오류와 우선순위

| 순서 | 상태 | 재현과 수정 완료 기준 |
| --- | --- | --- |
| 1 | 실기기 검증 대기 | 헤드셋형·글라스형 실기기 각각에서 위 경로를 시험하고 기기·OS·APK 버전과 성공 여부를 기록한다. 에뮬레이터의 로그인 화면만으로는 클라우드 가져오기를 검증할 수 없다. |
| 2 | 0.5.3 수정·실기기 확인 대기 | SBS `저장본 열기` 뒤 일반 2D 또는 VR180을 연다. `MainActivity.openEditor`의 저장본 처리가 전역 수동 모드를 설정한다. 저장본만 SBS Full·평면으로 열리고 다음 파일에는 기존 사용자 모드나 자동 판정이 적용되면 완료다. |
| 3 | 0.5.3 수정·실기기 확인 대기 | 사진 슬라이드쇼에서 SBS 편집기를 열고 다음 항목으로 넘어갈 시간을 기다린다. 편집 중 갤러리 타이머·영상·배경 음악이 진행되지 않아야 한다. 편집 닫기와 시스템 파일 선택 전후의 정상 재개까지 확인한다. |
| 4 | 0.5.3 수정·실기기 확인 대기 | 회전·배율 슬라이더에서 키보드 좌우 키를 눌러 증분을 확인한다. 작은 단위로 양방향 이동하고 원래 값에 돌아올 수 있어야 한다. 편집 창 바깥의 탭으로 초안이 닫히는지도 실기기에서 확인한다. |

0.5.3 수정 요약: 저장본은 해당 항목에만 SBS Full·평면을 적용하고 보기 설정 스피너를 바꾸지 않는다(`ViewerModes.kt`의 `resolvePresentation`). 편집기가 열려 있는 동안 `PlaybackHolds`와 `GalleryController.holdForEditor`가 영상·슬라이드쇼 타이머·배경 음악을 멈추고 편집 종료와 `onStart` 중 늦은 쪽에서 재개한다. 회전·배율 키 증분은 0.1°·0.1%이고, 편집 창 바깥 탭으로는 닫히지 않는다. 기기 확인 항목은 로컬 `review-local/0.5.3-device-test-checklist.md`에 있다.

큰 구조 개선이나 앱 비교를 다시 시작한다면 [Fable의 뷰어 재설계 검토](docs/VIEWER_REDESIGN.md)와 [XR 갤러리 앱 기능 비교](docs/XR_GALLERY_COMPARISON.md)를 읽고, 현재 코드와 차이를 확인한다. 라이브러리를 추가·교체하는 경우 [의존성과 라이선스](docs/LICENSES.md)를 갱신한다.

## 빌드와 검증 범위

- JDK 17, Android SDK 36, 저장소의 Gradle Wrapper를 사용한다. SDK 경로는 `local.properties` 또는 `ANDROID_HOME`에 둔다.

  ```powershell
  .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
  .\gradlew.bat :stereo-viewer:testDebugUnitTest :stereo-viewer:lintDebug
  ```

- 첫 줄은 앱 변경용이다. 두 번째 줄은 스테레오 라이브러리 변경에 사용한다. Windows 클라우드 동기화 폴더의 파일 잠금이 재현되면 빌드 출력 경로를 동기화 폴더 밖으로 옮긴다. 표준 APK 출력은 `app/build/outputs/apk/debug/app-debug.apk`다.
- **0.6.8(PR, 미병합)에서 확인** — JVM 62개·라이브러리 11개, lint 오류 0. XR 에뮬레이터: 공간 보기에서 사진이 조작부 바로 위에 놓이고(`SpaceLayout`, 패널 기준 아래쪽 고정), 크기 0.5~3.5배·거리 0.5~5 m 막대, 중심 맞추기 초기화, 하위 메뉴 ‹ 이전·뒤로 가기. 패널 모서리 반경(에뮬레이터 0.04 m ≈ 32 dp)에 맞춰 상단 여백 자동 조정. 사진 가장자리 드래그 크기 조절(ResizableComponent)과 Google 포토 여러 장 가져오기는 실기기 확인 필요.
- **0.6.5(main)에서 확인** — 2026-11-28 `main` 병합 후 앱 JVM 45개, lint 오류 0, 디버그 빌드. 0.5.4~0.6.5 버전별 변경과 남은 확인 항목은 각 PR(#10–#16) 본문에 있다. Play 출시 전 사용자 결정 사항(패키지 이름, OAuth 검증, 서명, 방침 게시)은 로컬 `review-local/play-release-readiness.md`에 있다.
- **0.5.2에서 확인** — 앱 JVM 17개, lint, 디버그 빌드 및 APK 서명 검증. Android 15 에뮬레이터에서 공급자 설정, Google 포토 앱 실행, Google 로그인 화면 진입, 외부 앱이 공유한 사진·영상 및 혼합 목록 확인. 개인 Google 포토 원본 다운로드나 XR 착용 검증은 남아 있다.
- **이전 버전에서 확인** — 0.4.0~0.5.0 XR 에뮬레이터에서 자동 정렬, Full Space 입체 미리보기·편집 복귀, JPEG 저장·SBS Full 재열기, 라이트·다크 전환. 0.5.1 Android 15 에뮬레이터에서 620→440dp 전환 시 편집·키보드 포커스 유지와 겹침 실패 시 좌우 교환 유지.
- 0.5.2 검증 APK의 로컬 경로는 `review-local/apk/xr-image-viewer-0.5.2-debug.apk`다. SHA-256은 `6EC05DB1FBB806B1F133F94AD7A00BCF1A11080D0F24BBA8C1906657A5F38FCE`다. PR의 병합 SHA, 설치한 APK, 시험한 기기를 같은 기록에 남긴다.
