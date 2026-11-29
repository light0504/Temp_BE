$ErrorActionPreference = 'Stop'
$pidFile = Join-Path $PSScriptRoot '.run\server.pid'
if (-not (Test-Path -LiteralPath $pidFile)) { Write-Host 'Dừng bằng Ctrl+C tại cửa sổ đang chạy.'; exit 0 }
$simulationPid = [int](Get-Content -LiteralPath $pidFile -Raw)
$simulationProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$simulationPid"
$expectedScript = Join-Path $PSScriptRoot 'server.py'
if ($simulationProcess -and $simulationProcess.CommandLine -and $simulationProcess.CommandLine.Contains($expectedScript)) {
    Stop-Process -Id $simulationPid
    Write-Host 'Đã dừng mô phỏng.'
}
Remove-Item -LiteralPath $pidFile
