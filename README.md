# 메이저링크 — 사이트 주소 모음 안드로이드 앱

[majorlink2.com](https://majorlink2.com) 에 등록된 **카테고리별 사이트 주소를 한눈에 보고, 복사·바로 열기** 할 수 있는 Android 앱입니다.

- 실시간 목록 불러오기 (원본 사이트 파싱)
- 카테고리 칩 / 검색
- **주소 복사** · 브라우저로 열기
- **GitHub Actions** 로 APK 자동 빌드
- **인앱 업데이트** (재설치 없이 새 버전 설치 유도)

---

## 폴더 구조

```
사이트 링크/
├── APK/                          ← Android 프로젝트
│   ├── app/
│   ├── version.properties        ← 앱 버전 (여기만 올리면 됨)
│   ├── scripts/generate-keystore.ps1
│   └── gradlew / gradlew.bat
├── version.json                  ← 인앱 업데이트 메타 (릴리즈 시 갱신)
├── .github/workflows/build-apk.yml
└── README.md
```

---

## 기능 요약

| 기능 | 설명 |
|------|------|
| 목록 | majorlink2.com 카테고리·링크 자동 수집 |
| 복사 | 사이트 주소를 클립보드에 복사 |
| 열기 | 기본 브라우저로 이동 |
| 새로고침 | 상단 버튼으로 최신 주소 다시 로드 |
| 업데이트 | GitHub Release / version.json 의 새 versionCode 감지 후 APK 설치 |

---

## 1) GitHub 에 올려서 빌드하기

### 1-1. 저장소 준비

1. 이 폴더 전체를 GitHub 저장소로 push 합니다.
2. 저장소 **Settings → Secrets and variables → Actions** 에 아래 시크릿을 등록합니다.

### 1-2. GitHub Secrets (서명 + 인앱 업데이트용)

| Secret 이름 | 설명 |
|-------------|------|
| `KEYSTORE_BASE64` | `release.keystore` 파일을 Base64 인코딩한 문자열 |
| `KEYSTORE_PASSWORD` | 키스토어 비밀번호 |
| `KEY_ALIAS` | 키 별칭 (예: `sitelink`) |
| `KEY_PASSWORD` | 키 비밀번호 |

> **같은 키스토어로 계속 서명**해야 기존 설치 앱 위에 업데이트가 됩니다.  
> 키를 바꾸면 “다른 앱”으로 인식되어 덮어쓰기가 안 됩니다.

#### 키스토어 생성 (Windows)

```powershell
cd APK
.\scripts\generate-keystore.ps1
```

출력된 `KEYSTORE_BASE64` 등을 GitHub Secrets 에 그대로 넣으면 됩니다.

### 1-3. 빌드 실행

- `main` / `master` 에 `APK/` 변경을 push → **APK artifact** 생성  
- **Actions → Build Android APK → Run workflow**  
  - `create_release: true` 이면 **GitHub Release** 도 만들고,  
    앱이 그 릴리즈를 감지해 **인앱 업데이트** 할 수 있습니다.

빌드 시 자동으로 주입되는 값:

- `GITHUB_OWNER` = 저장소 소유자
- `GITHUB_REPO` = 저장소 이름  

→ 앱의 업데이트 체크 URL 이 이 저장소를 바라봅니다.

---

## 2) 버전 올리는 방법 (인앱 업데이트)

1. `APK/version.properties` 수정:

```properties
VERSION_CODE=2
VERSION_NAME=1.0.1
```

- **VERSION_CODE**: 정수, **반드시 이전보다 크게** (인앱 업데이트 비교 기준)
- **VERSION_NAME**: 표시용 (예: 1.0.1)

2. 커밋 후 GitHub 에 push  
3. Actions 에서 **Run workflow** (`create_release: true`)  
4. Release 가 만들어지면, 이미 설치한 앱이 다음 실행 시 업데이트를 안내합니다.

업데이트 감지 순서:

1. `https://raw.githubusercontent.com/{owner}/{repo}/main/version.json`
2. 없으면 `GitHub Releases latest` API 의 `.apk` 에셋

---

## 3) 로컬 빌드 (선택)

Android Studio 로 `APK` 폴더를 Open 하거나:

```powershell
cd APK
# local.properties 에 sdk.dir 설정 (local.properties.example 참고)
.\gradlew.bat assembleRelease
```

출력: `APK/app/build/outputs/apk/release/`

---

## 4) 설치 시 참고 (안드로이드)

- **알 수 없는 앱 설치** 허용 필요 (사이드로딩)
- 업데이트 시 **이 소스로 인한 앱 설치 허용** 안내가 뜰 수 있음
- 최소 Android 8.0 (API 26)

---

## 기술 스택

- Kotlin + Jetpack Compose (Material 3)
- OkHttp + Jsoup (목록 파싱)
- GitHub Actions (JDK 17, Gradle 8.7)
- FileProvider 로 APK 설치 인텐트

---

## 커스터마이즈

- 원본 URL: `APK/app/build.gradle.kts` 의 `SOURCE_URL` (`https://majorlink2.com`)
- 앱 이름: `APK/app/src/main/res/values/strings.xml`
- 패키지명: `applicationId` (`com.majorlink.sitelink`) — 바꾸면 다른 앱으로 취급됩니다

---

## 면책

이 앱은 **공개 링크 디렉터리 정보를 모바일에서 보기 쉽게 보여주는 클라이언트**입니다.  
연결되는 외부 사이트의 적법성·안전성은 보장하지 않으며, 이용 책임은 사용자에게 있습니다.
