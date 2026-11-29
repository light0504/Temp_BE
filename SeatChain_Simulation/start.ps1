param([int]$Port = 8095)
$ErrorActionPreference = 'Stop'
$simulationRoot = $PSScriptRoot
$simulationPython = Join-Path $simulationRoot '.venv\Scripts\python.exe'
try {
    $runningSimulation = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/api/health" -TimeoutSec 1
    if ($runningSimulation.application -eq 'SeatChain Simulation') {
        Write-Host "Mô phỏng đang chạy: http://127.0.0.1:$Port"
        exit 0
    }
} catch { }
if (-not (Test-Path -LiteralPath $simulationPython)) {
    python -m venv (Join-Path $simulationRoot '.venv')
    if ($LASTEXITCODE -ne 0) { throw 'Không tạo được môi trường Python.' }
    & $simulationPython -m pip install -r (Join-Path $simulationRoot 'requirements.lock.txt')
    if ($LASTEXITCODE -ne 0) { throw 'Không cài được bộ giải.' }
}
& $simulationPython -X utf8 (Join-Path $simulationRoot 'server.py') --port $Port
