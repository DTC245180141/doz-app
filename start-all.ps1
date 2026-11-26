Write-Host "1. Khoi dong PostgreSQL & Redis (Docker)..." -ForegroundColor Cyan
Set-Location C:\androi
docker compose up -d

Write-Host "2. Mo cua so chay Rust Backend..." -ForegroundColor Cyan
Start-Process powershell -ArgumentList "-NoExit", "-Command", "Set-Location C:\androi\backend-rust; cargo run"

Write-Host "3. Mo cua so chay Cloudflare Tunnel..." -ForegroundColor Cyan
Start-Process powershell -ArgumentList "-NoExit", "-Command", "cloudflared tunnel --url http://localhost:8080"

Write-Host "Da kich hoat xong! Hay copy URL trycloudflare.com moi neu ban muon build lai APK." -ForegroundColor Green
