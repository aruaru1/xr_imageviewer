# 개인정보처리방침 (초안) · Privacy Policy (Draft)

> 게시 전 확인할 것: 운영자 이름·연락처, 시행일, 실제 배포 패키지 이름, 호스팅 URL을 채우고, 기능이 바뀌면 이 문서도 함께 고칩니다. 이 초안은 법률 자문이 아니며 0.6.5 앱 코드의 실제 동작을 기준으로 작성했습니다.

- 앱: XR Image Viewer (Android XR용 사진·영상 뷰어)
- 운영자: `［이름 또는 상호］` · 연락처: `［이메일］`
- 시행일: `［YYYY-MM-DD］`

---

## 한국어

### 1. 요약

XR Image Viewer는 사용자가 직접 고른 사진·영상을 **기기 안에서** 보여 주고 SBS(좌우) 사진을 만드는 앱입니다. 운영자는 사용자의 사진, 영상, 계정 정보, 이용 기록을 수집하거나 서버로 전송하지 않습니다. 앱에는 광고, 분석, 충돌 보고 SDK가 없습니다.

### 2. 앱이 다루는 정보와 처리 방식

| 정보 | 어디서 | 어떻게 쓰는지 | 저장·전송 |
| --- | --- | --- | --- |
| 사용자가 고른 사진·영상 | 기기 사진 선택기, 파일·폴더, 공유 | 화면에 표시, SBS 합성 | 기기 안에서만 처리. 운영자에게 전송하지 않음 |
| 폴더·파일 접근 권한(URI), 최근 본 항목·즐겨찾기 목록, 영상 이어보기 위치, 화면 설정 | 앱 사용 중 | 다음 실행 때 다시 열기 | 앱 전용 저장소(SharedPreferences)에만 저장 |
| NAS 주소·사용자 이름·비밀번호 (WebDAV, SMB) | 사용자가 입력 | 해당 NAS에 직접 연결 | **저장하지 않음**. 연결 중 메모리에만 두고, 사용자가 입력한 NAS 외의 곳으로 보내지 않음 |
| DLNA 서버 주소 | 사용자가 입력 | 같은 네트워크의 미디어 서버에 직접 연결 | 저장하지 않음 |
| Google 계정 승인 토큰(OAuth, `photospicker.mediaitems.readonly`) | "Google 포토에서 가져오기"·"Google 포토에서 가져와 보기"를 누를 때 | Google Photos Picker로 사용자가 고른 사진만 가져옴 | 토큰은 저장하지 않음. 요청은 Google 서버로만 감 |
| Google 포토에서 고른 사진의 사본 | 위와 같음 | SBS 편집 또는 감상 | 앱 전용 임시 공간(캐시)에만 복사. SBS 편집용은 편집을 닫으면, 감상용은 다음 가져오기를 마친 뒤 더 보고 있지 않으면 지우고, 앱을 새로 시작하면 모두 지움. 사용자가 "기기에 저장"을 누른 사진만 기기의 사진 폴더(XR Image Viewer)에 사본을 남김. 운영자나 다른 서비스로 보내지 않음 |
| 머리 위치(헤드 트래킹) | Android XR 기기, '따라오기' 또는 파노라마 중심 맞추기 | 콘텐츠를 시야 앞에 배치 | 실시간으로만 쓰고 저장·전송하지 않음 |
| 배경 음악 파일 | 사용자가 고름 | 슬라이드쇼 재생 | 기기 안에서만 재생 |

앱이 만든 SBS JPEG는 사용자가 저장 위치를 고른 곳에만 저장됩니다.

### 3. 제3자 서비스

- **Google Photos Picker / Google Identity**: Google 포토에서 사진을 고를 때만 사용합니다. Google의 [개인정보처리방침](https://policies.google.com/privacy)과 [Google API 서비스 사용자 데이터 정책](https://developers.google.com/terms/api-services-user-data-policy)이 적용됩니다. 앱의 Google 사용자 데이터 사용은 제한적 사용(Limited Use) 요건을 따릅니다.
- **ARCore / Android XR 시스템 서비스**: XR 기능 제공에 Google 서비스 약관이 적용됩니다.
- 사용자가 연결한 NAS·미디어 서버는 사용자가 관리하는 서버입니다.

### 4. 권한

인터넷(NAS·Google 포토 연결), 헤드 트래킹(Android XR, 선택 기능)만 요청합니다. 사진·파일은 Android의 선택기를 통해 사용자가 고른 항목에만 접근합니다.

### 5. 보관과 삭제

앱 설정·목록은 기기에만 있으며, 앱 데이터 삭제 또는 앱 제거로 모두 지워집니다. 운영자 서버에 저장된 정보는 없습니다. Android 기기 백업이 켜져 있으면 앱 설정이 사용자의 Google 계정 백업에 포함될 수 있습니다(운영자는 접근할 수 없음).

### 6. 아동

이 앱은 아동을 대상으로 하지 않으며 아동의 개인정보를 수집하지 않습니다.

### 7. 문의

`［이메일］`

---

## English

### 1. Summary

XR Image Viewer shows photos and videos that you choose and creates side-by-side (SBS) stereo photos **on your device**. The developer does not collect or transmit your photos, videos, account data or usage data to any server. The app contains no advertising, analytics or crash-reporting SDKs.

### 2. Data the app handles

| Data | Source | Purpose | Storage and sharing |
| --- | --- | --- | --- |
| Photos and videos you pick | System photo picker, files and folders, share sheet | Display, SBS composition | Processed on device only; never sent to the developer |
| Folder/file access grants (URIs), recents and favourites, video resume positions, display settings | While you use the app | Reopen items next time | App-private storage (SharedPreferences) only |
| NAS address, user name and password (WebDAV, SMB) | You enter them | Connect directly to that NAS | **Not stored**. Kept in memory while connected, sent only to the NAS you entered |
| DLNA server address | You enter it | Connect to a media server on your network | Not stored |
| Google authorization token (OAuth, `photospicker.mediaitems.readonly`) | When you import from Google Photos | Fetch only the photos you pick through the Google Photos Picker | Token not stored; requests go only to Google |
| Copies of photos picked in Google Photos | Same | SBS editing or viewing | Copied only to the app's private temporary storage (cache). SBS copies are deleted when the editor closes, viewing copies after the next import once you are no longer viewing them, and all copies when the app starts again. Only photos you save with "Save to device" are kept, in the Pictures/XR Image Viewer folder. Never sent to the developer or other services |
| Head pose (head tracking) | Android XR devices, for "follow" or recentering panoramas | Place content in front of you | Used in real time only; not stored or shared |
| Background music file | You pick it | Slideshow playback | Played on device only |

SBS JPEGs are saved only where you choose.

### 3. Third-party services

- **Google Photos Picker / Google Identity**: used only when you pick photos from Google Photos. Google's [Privacy Policy](https://policies.google.com/privacy) and the [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy) apply, including the Limited Use requirements.
- **ARCore / Android XR system services**: Google Terms of Service apply to XR features.
- NAS and media servers you connect to are operated by you.

### 4. Permissions

Internet (NAS and Google Photos connections) and head tracking (Android XR, optional). Photos and files are accessed only through Android pickers, for the items you select.

### 5. Retention and deletion

Settings and lists stay on your device and are removed when you clear the app's data or uninstall it. Nothing is stored on developer servers. If Android device backup is on, app settings may be included in your Google account backup (not accessible to the developer).

### 6. Children

The app is not directed at children and does not collect children's personal information.

### 7. Contact

`［email］`
