<#
  앵콜골목 백엔드를 EC2에 올린다(PC의 PowerShell에서 실행).

  처음 한 번(서버 설치 + .env 올리기 + 앱 올리기):
    powershell -ExecutionPolicy Bypass -File deploy\deploy.ps1 -Server 3.35.10.20 -Key C:\keys\encore.pem -Setup

  그 뒤 코드를 고칠 때마다(1~2분, 다시 켜지는 10~20초 동안 끊김):
    powershell -ExecutionPolicy Bypass -File deploy\deploy.ps1 -Server 3.35.10.20 -Key C:\keys\encore.pem

  .env만 바꿨을 때: -UploadEnv 를 붙인다.
  -Server 에 IP를 넣으면 주소는 <IP의 점을 -로>.sslip.io 가 된다(직접 정한 도메인이면 그 이름을 넣는다).
  끝나면 frontend\vercel.json 의 백엔드 주소도 이 주소로 맞춘다.
#>
param(
  [Parameter(Mandatory = $true)][string]$Server,
  [Parameter(Mandatory = $true)][string]$Key,
  [string]$User = 'ubuntu',
  [string]$EnvFile = '',
  [switch]$Setup,
  [switch]$UploadEnv,
  [switch]$SkipBuild
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $EnvFile) { $EnvFile = Join-Path $root '.env.production' }

if ($Server -match '^\d{1,3}(\.\d{1,3}){3}$') { $domain = ($Server -replace '\.', '-') + '.sslip.io' } else { $domain = $Server }
$target = "$User@$Server"
$sshOpts = @('-i', $Key, '-o', 'StrictHostKeyChecking=accept-new', '-o', 'ConnectTimeout=15')

function Invoke-Remote([string]$cmd) {
  & ssh @sshOpts $target $cmd
  if ($LASTEXITCODE -ne 0) { throw "서버 명령 실패: $cmd" }
}
function Send-File([string]$local, [string]$remote) {
  & scp @sshOpts $local "${target}:$remote"
  if ($LASTEXITCODE -ne 0) { throw "파일 보내기 실패: $local" }
}

if (-not (Test-Path $Key)) { throw "키 파일이 없어요: $Key" }

if ($Setup) {
  Write-Host "== 1/4 서버 설치 (몇 분 걸려요)" -ForegroundColor Cyan
  Send-File (Join-Path $PSScriptRoot 'ec2-setup.sh') '/tmp/ec2-setup.sh'
  # IP를 넣었으면 서버가 스스로 <IP>.sslip.io 를 만들고, 도메인을 넣었으면 그 이름을 쓴다
  $domainArg = if ($domain -eq $Server) { $Server } else { '' }
  Invoke-Remote "sed -i 's/\r$//' /tmp/ec2-setup.sh && sudo bash /tmp/ec2-setup.sh $domainArg"
  $UploadEnv = $true
}

if ($UploadEnv) {
  Write-Host "== 2/4 .env 올리기 ($EnvFile)" -ForegroundColor Cyan
  if (-not (Test-Path $EnvFile)) { throw ".env.production 이 없어요. .env.production.example 을 복사해 값을 채워 주세요." }
  $pw = (Get-Content $EnvFile | Where-Object { $_ -match '^ADMIN_PASSWORD=' }) -replace '^ADMIN_PASSWORD=', ''
  if ($pw.Length -lt 10) { throw "ADMIN_PASSWORD는 공개 서버라 10자 이상으로 정해 주세요." }
  Send-File $EnvFile '/tmp/encore.env'
  Invoke-Remote "sudo install -o encore -g encore -m 600 /tmp/encore.env /opt/encore/.env && rm -f /tmp/encore.env && sudo sed -i 's/\r$//' /opt/encore/.env"
}

$jar = Join-Path $root 'backend\build\libs\backend-0.0.1-SNAPSHOT.jar'
if (-not $SkipBuild) {
  Write-Host "== 3/4 서버 빌드" -ForegroundColor Cyan
  if (-not $env:JAVA_HOME) {
    $jdk = Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-21*' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
  }
  Push-Location (Join-Path $root 'backend')
  try {
    & .\gradlew.bat bootJar -q
    if ($LASTEXITCODE -ne 0) { throw '빌드 실패' }
  } finally { Pop-Location }
}
if (-not (Test-Path $jar)) { throw "빌드 결과가 없어요: $jar" }

Write-Host "== 4/4 올리고 다시 켜기" -ForegroundColor Cyan
Send-File $jar '/tmp/app.jar'
Invoke-Remote "sudo install -o encore -g encore -m 644 /tmp/app.jar /opt/encore/app.jar && rm -f /tmp/app.jar && sudo systemctl restart encore"

Write-Host "서버가 켜지기를 기다려요 (최대 90초)"
$ok = $false
for ($i = 0; $i -lt 45; $i++) {
  Start-Sleep -Seconds 2
  try {
    $r = Invoke-WebRequest -UseBasicParsing -TimeoutSec 5 "https://$domain/api/v1/events/current"
    if ($r.StatusCode -eq 200) { $ok = $true; break }
  } catch { }
}

# 화면(Vercel)이 /api 를 넘길 곳을 이 서버로 맞춘다
$vercel = Join-Path $root 'frontend\vercel.json'
$json = Get-Content $vercel -Raw -Encoding UTF8
$new = [regex]::Replace($json, 'https://[^/"]+/api/:path\*', "https://$domain/api/:path*")
if ($new -ne $json) {
  [IO.File]::WriteAllText($vercel, $new, (New-Object Text.UTF8Encoding $false))
  Write-Host "frontend\vercel.json 의 백엔드 주소를 https://$domain 으로 바꿨어요. Vercel에 다시 올려 주세요." -ForegroundColor Yellow
}

if ($ok) {
  Write-Host "배포 끝: https://$domain/api/v1/events/current 가 응답해요." -ForegroundColor Green
} else {
  Write-Host "90초 안에 응답이 없어요. 서버 기록 보기: ssh -i $Key $target 'sudo journalctl -u encore -n 80'" -ForegroundColor Red
  exit 1
}
