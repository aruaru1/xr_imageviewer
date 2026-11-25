# immerGallery와 XR Image Viewer 기능 비교

immerGallery는 폴더 탐색부터 여러 사진·영상의 연속 재생까지 지원한다. XR Image Viewer의 출발점은 한 파일의 2D·SBS 표시와 사진 두 장으로 SBS JPEG 만들기였다. 이번 비교는 두 앱의 기능 안내와 XR Image Viewer 소스를 기준으로 했다.

## 비교 기준

2026년 11월 25일 확인한 미국 Google Play 공개 페이지에는 immerGallery가 US$29.99로 표시됐다. 개발사 변경 기록의 Android XR 최초 릴리스는 2026년 11월 2일자 버전 1.4.6, 빌드 299다. 개발사는 Galaxy XR의 손 추적·컨트롤러 최적화와 XREAL Aura 시야각 시뮬레이션을 공개했다. 해당 공지 시점에 Aura 실기기 검증은 남아 있었다. 아래 표에서 Android XR 상품 페이지의 설명과 여러 플랫폼에 걸친 변경 기록을 구분했다. [Google Play](https://play.google.com/store/apps/details?id=com.immerVR.immerGallery) · [개발사 공지](https://immernews.com/immergallery-1-4-6-cloud-gallery-dynamic-ambience/) · [변경 기록](https://immervr.com/Changelog.html)

## 추가 가능한 기능

| 기능 | immerGallery의 범위 | 기존 XR Image Viewer의 격차 | 구현 경로 |
| --- | --- | --- | --- |
| 갤러리 탐색 | 로컬 폴더, 미리보기, 정렬, 즐겨찾기 | 파일 한 건 선택과 WebDAV 폴더 목록 | Android 문서 선택 권한으로 폴더 탐색, 여러 항목 선택과 재생 목록 |
| 혼합 슬라이드쇼 | 사진·동영상 연속 감상, 음악과 음성 해설 | 하나씩 다시 선택 | 사진 타이머와 영상 종료 이벤트를 연결하고 사용자가 고른 음원을 재생 |
| 스테레오 배치 | 좌우·상하 분할, 여러 영상 배치 | 2D와 전체 폭·반폭 SBS | SceneCore 상하 분할과 한눈 미리보기 |
| 파노라마 | VR180, VR360, 파노라마 사진·영상 | 평면 패널만 지원 | SceneCore 반구·구와 등거리 원통 투영 소스 |
| 포맷 자동 선택 | 여러 카메라와 파일 힌트 자동 인식, 수동 변경 | 매번 배치를 직접 선택 | 확인 가능한 파일명·메타데이터 신호와 사용자 재선택 |
| 영상 제어 | 이어 보기, 자막, 반복, 애플리케이션 설정 | 기본 재생·일시정지와 위치 이동 | Media3 재생 상태·트랙 API와 사용자 설정 |
| NAS | 직접 SMB·UPnP 폴더 탐색과 재생 | HTTPS WebDAV와 시스템 문서 제공자 | SMB2/3 읽기, 조건이 맞는 UPnP 서버 브라우징 |
| 외부 갤러리 | 다운로드 콘텐츠 및 ZIP 갤러리 | 파일·폴더 선택 | 사용자가 선택한 로컬 ZIP을 안전한 범위에서 가져오기 |

상품 설명과 파일 형식의 출처는 개발사와 스토어 페이지다. [Google Play](https://play.google.com/store/apps/details?id=com.immerVR.immerGallery) · [형식과 기능](https://immervr.com/immerGallery.html) · [SceneCore 공간 영상](https://developer.android.com/develop/xr/jetpack-xr-sdk/add-spatial-video)

## 부분 구현과 외부 한계

| 기능 | 제공 가능한 범위와 남은 조건 |
| --- | --- |
| 카메라 원본과 특수 코덱 | 검증 가능한 MPO·JPS·일반 파노라마 경로부터 지원할 수 있다. Insta360 원본의 모델별 보정, 이중 어안 스티칭, 3D HEIC와 MV-HEVC는 형식과 하드웨어별 검증이 필요하다. Quest/PICO의 8K·Blu-ray 3D 지원 기록을 두 Android XR 기기의 동등 지원으로 볼 수 없다. [변경 기록](https://immervr.com/Changelog.html) · [Android XR MV-HEVC](https://developer.android.com/develop/xr/jetpack-xr-sdk/add-spatial-video) |
| 포맷 인식 | 알려진 메타데이터와 파일명은 신뢰할 수 있다. 태그 없는 일반 이미지와 SBS의 구분은 화면 비율만으로 확정할 수 없다. |
| 클라우드 | Nextcloud 파일은 신뢰된 HTTPS WebDAV로 접근할 수 있다. Dropbox·OneDrive 직접 OAuth에는 앱 등록과 실계정 검증이 필요하다. Google Photos 전체 라이브러리 자동 열거는 공개 API 범위에 없으며 선택기에서 허용한 항목을 사용할 수 있다. [Cloud Gallery 공지](https://immernews.com/immergallery-1-4-6-cloud-gallery-dynamic-ambience/) · [Google Photos API 변경](https://developers.google.com/photos/support/updates) |
| 원격 파일 관리 | NAS 읽기·재생 범위가 우선이다. 원격 이동·삭제·이름 변경은 쓰기 권한과 사용자가 의도한 대상 확인이 별도로 필요하다. |
| 공유 감상 | 여러 기기의 시간 동기화와 세션 인증, 운영할 전송 경로가 필요하다. 로컬 재생 구현과는 별도다. |
| 콘텐츠와 테마 | 자체 테마 및 사용자가 가져온 자료를 사용할 수 있다. immerGallery의 큐레이션 사진, 상용 씬·효과·DLC는 제3자의 콘텐츠다. |
| 기기별 동작 | 시야각, 눈별 방향, 영상 코덱, 손 추적·컨트롤러는 Galaxy XR과 Aura에서 각각 확인해야 한다. |

## 계획과 검토

Astra가 형식·갤러리·네트워크 구현을 분리하고 재생과 파일 권한 수명주기를 설계했다. Claude Fable 5.2가 사진과 영상의 표면 분리, 두 눈 배치 비율, 태그 없는 파일에서의 오인식, 보관함 권한, 서명 SMB, DLNA 주소 제한, ZIP 경로 및 압축 상한을 검토했다. Sol 구현에는 이 경계와 기존 Quest_HUD 호스트 API를 반영했다.

SMB는 TCP 445의 지정된 호스트와 공유 폴더에 서명된 인증 세션으로 연결한다. DLNA는 직접 입력한 사설 IPv4 설명 주소와 같은 IP·포트의 탐색·미디어 응답을 사용하며, SSDP 자동 발견은 제공 범위 밖이다. 일반 HTTP는 이 DLNA 경로에서 사용하며 계정 정보를 보내지 않는다. [Android 로컬 네트워크 권한](https://developer.android.com/privacy-and-security/local-network-permission)

## 버전 0.2.0 검증 범위

- 로컬 폴더 열기, 앱 재시작 후 폴더 다시 열기, 썸네일과 정렬, 즐겨찾기 추가, 다음 영상 재생, 사진→영상→사진 슬라이드쇼, 사용자 ZIP에서 가져오기를 제공한다. 파일 선택기에서 읽기 권한을 지속할 수 있는 항목만 재시작 후 즐겨찾기·최근 목록에서 연다.
- 직접 제작한 표본으로 에뮬레이터에서 상하 분할 사진과 영상, 사진의 눈 순서 교환, VR180, GPano VR360, 두 JPEG를 담은 MPO를 열었다. 영상의 눈 순서는 컨테이너에 기록된 순서를 사용한다. 2D와 SBS, 기존 사진 두 장 합성과 WebDAV 경로도 유지한다.
- SMB·DLNA는 원격 서버에서 사진·영상 읽기 경로를 제공한다. 테스트는 DLNA 주소·XML과 SMB 경로·암호 연산을 다룬다. 두 헤드셋의 양안 출력·코덱 한계, 개인 Google Photos 계정, 실제 NAS의 인증·영상 탐색은 환경별 확인 범위다.
