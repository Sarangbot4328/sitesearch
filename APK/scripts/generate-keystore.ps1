# 릴리즈 서명 키스토어 생성 + GitHub Secrets 용 Base64 출력
# 사용법: PowerShell 에서
#   cd APK
#   .\scripts\generate-keystore.ps1

param(
    [string]$Alias = "sitelink",
    [string]$StorePass = "",
    [string]$KeyPass = "",
    [string]$OutFile = "release.keystore"
)

$ErrorActionPreference = "Stop"

if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) {
    Write-Host "keytool 을 찾을 수 없습니다. JDK 가 PATH 에 있는지 확인하세요." -ForegroundColor Red
    exit 1
}

if ([string]::IsNullOrWhiteSpace($StorePass)) {
    $secure = Read-Host "키스토어 비밀번호 입력" -AsSecureString
    $StorePass = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    )
}
if ([string]::IsNullOrWhiteSpace($KeyPass)) {
    $KeyPass = $StorePass
}

if (Test-Path $OutFile) {
    Write-Host "이미 존재: $OutFile — 덮어쓰지 않습니다." -ForegroundColor Yellow
} else {
    keytool -genkeypair -v `
        -keystore $OutFile `
        -alias $Alias `
        -keyalg RSA `
        -keysize 2048 `
        -validity 10000 `
        -storepass $StorePass `
        -keypass $KeyPass `
        -dname "CN=SiteLink, OU=Mobile, O=SiteLink, L=Seoul, ST=Seoul, C=KR"
    Write-Host "생성됨: $OutFile" -ForegroundColor Green
}

$bytes = [IO.File]::ReadAllBytes((Resolve-Path $OutFile))
$b64 = [Convert]::ToBase64String($bytes)

Write-Host ""
Write-Host "===== GitHub Repository Secrets 에 등록 =====" -ForegroundColor Cyan
Write-Host "KEYSTORE_BASE64  = (아래 한 줄 전체)"
Write-Host $b64
Write-Host ""
Write-Host "KEYSTORE_PASSWORD = $StorePass"
Write-Host "KEY_ALIAS         = $Alias"
Write-Host "KEY_PASSWORD      = $KeyPass"
Write-Host "=============================================" -ForegroundColor Cyan
Write-Host "주의: 키스토어와 비밀번호를 분실하면 같은 앱으로 업데이트 서명 불가!" -ForegroundColor Yellow

$b64 | Set-Clipboard -ErrorAction SilentlyContinue
Write-Host "KEYSTORE_BASE64 를 클립보드에 복사했습니다 (가능한 경우)."
