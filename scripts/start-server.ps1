$ErrorActionPreference = "Stop"
$RootDir = "C:\androi"
$BackendDir = "C:\androi"
$Port = 8080
$DomainUrl = "https://api.duanlqd.tech"

Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  SOUL-LINK: KHOI DONG HE THONG SERVER" -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan

# [1/4] Khoi dong Docker Compose (PostgreSQL & Redis)
Write-Host "`n[1/4] Kiem tra & bat Docker containers (Postgres, Redis)..." -ForegroundColor Yellow
Set-Location $RootDir
docker compose up -d
if ($LASTEXITCODE -ne 0) {
    Write-Host "[LOI] Khong bat duoc Docker. Hay mo Docker Desktop truoc!" -ForegroundColor Red
    exit 1
}
Start-Sleep -Seconds 2
Write-Host "      -> Docker containers da san sang." -ForegroundColor Green

# [2/4] Kiem tra Cloudflare Tunnel Service
Write-Host "`n[2/4] Kiem tra Cloudflare Tunnel ($DomainUrl)..." -ForegroundColor Yellow
$TunnelService = Get-Service -Name "*cloudflared*" -ErrorAction SilentlyContinue
if ($null -ne $TunnelService) {
    if ($TunnelService.Status -ne "Running") {
        Start-Service $TunnelService.Name
        Write-Host "      -> Da khoi dong lai service $($TunnelService.Name)." -ForegroundColor Green
    } else {
        Write-Host "      -> Tunnel service ($($TunnelService.Name)) dang chay on dinh." -ForegroundColor Green
    }
} else {
    Write-Host "      [CANH BAO] Khong tim thay Windows Service cloudflared. Kiem tra lai neu test qua mang ngoai." -ForegroundColor DarkYellow
}

# [3/4] Giai phong cong 8080 neu bi chiem & khoi chay Rust Axum Backend
Write-Host "`n[3/4] Khoi dong Rust Axum Backend tren cong $Port..." -ForegroundColor Yellow
$OldConn = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
if ($null -ne $OldConn) {
    $OldPid = $OldConn.OwningProcess
    Write-Host "      -> Phat hien tien trinh cu (PID: $OldPid) dang giu cong $Port, dang tat..." -ForegroundColor DarkYellow
    Stop-Process -Id $OldPid -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 1
}

Start-Process powershell -ArgumentList "-NoExit", "-Command", "cd '$BackendDir'; Write-Host '=== RUST AXUM SERVER LOGS ===' -ForegroundColor Green; cargo run --release --bin backend-rust"

# [4/4] Cho Backend mo cong va kiem tra ket noi
Write-Host "`n[4/4] Dang cho Rust Backend mo cong $Port..." -ForegroundColor Yellow
$MaxRetries = 30
$Ready = $false
for ($i = 1; $i -le $MaxRetries; $i++) {
    $Check = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
    if ($null -ne $Check) {
        $Ready = $true
        break
    }
    Start-Sleep -Seconds 1
}

if ($Ready) {
    Write-Host "`n==========================================" -ForegroundColor Green
    Write-Host "  SERVER DA SAN SANG TEST!" -ForegroundColor Green
    Write-Host "  - Local API  : http://127.0.0.1:$Port" -ForegroundColor White
    Write-Host "  - Public API : $DomainUrl" -ForegroundColor White
    Write-Host "  - Log Backend: Hien thi o cua so PowerShell ben canh" -ForegroundColor White
    Write-Host "==========================================" -ForegroundColor Green
} else {
    Write-Host "`n[LOI] Qua thoi gian cho nhung cong $Port chua mo. Xem loi trong cua so Rust Server!" -ForegroundColor Red
}
