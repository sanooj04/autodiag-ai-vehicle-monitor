# FreeLLMAPI self-healing watcher - auto-repairs config and keeps proxy alive
param([int]$IntervalSec = 20)
$ErrorActionPreference = 'SilentlyContinue'

$ConfigPath = Join-Path $env:USERPROFILE '.codex\config.toml'
$ProxyPort  = 31415
$ProxyExe   = 'C:\Program Files\WindowsApps\TashAhmed.FreeLLMAPI_0.16.77.0_x64__6nczed04ys4da\app\FreeLLMAPI.exe'
$ApiKey     = 'freellmapi-46f783b871946c064ae7c84c8a3ce1c66364ca7485cd6334'
$LogPath    = Join-Path $PSScriptRoot 'freellmapi-watcher.log'

function Write-Log($msg) {
    $line = '[{0}] {1}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $msg
    Add-Content -Path $LogPath -Value $line -Encoding UTF8
    Write-Host $line
}

function Test-ProxyPort {
    $conn = Get-NetTCPConnection -LocalPort $ProxyPort -State Listen -ErrorAction SilentlyContinue
    return [bool]$conn
}

function Ensure-Proxy {
    if (Test-ProxyPort) { return $true }
    Write-Log "Proxy down on port $ProxyPort - restarting FreeLLMAPI..."
    if (Test-Path -LiteralPath $ProxyExe) {
        Start-Process -FilePath $ProxyExe -WindowStyle Hidden
    } else {
        Write-Log "Proxy exe not found at $ProxyExe"
        return $false
    }
    for ($i = 0; $i -lt 20; $i++) {
        Start-Sleep -Seconds 1
        if (Test-ProxyPort) { Write-Log "Proxy restored on port $ProxyPort"; return $true }
    }
    Write-Log "Proxy failed to come back up"
    return $false
}

function Test-Api {
    $h = @{ Authorization = "Bearer $ApiKey" }
    try {
        $r = Invoke-WebRequest -Uri "http://127.0.0.1:$ProxyPort/v1/models" -Headers $h -TimeoutSec 10 -UseBasicParsing
        return ($r.StatusCode -eq 200)
    } catch { return $false }
}

function Ensure-Config {
    if (-not (Test-Path -LiteralPath $ConfigPath)) {
        Write-Log "config.toml missing - cannot repair"
        return
    }
    $content = Get-Content -LiteralPath $ConfigPath -Raw
    $hasModel    = $content -match 'model\s*=\s*"auto"'
    $hasProvider = $content -match 'model_provider\s*=\s*"freellmapi"'
    $hasBlock    = $content -match '\[model_providers\.freellmapi\]'
    $hasBase     = $content -match 'base_url\s*=\s*"http://127\.0\.0\.1:31415/v1"'
    if ($hasModel -and $hasProvider -and $hasBlock -and $hasBase) { return }
    Write-Log "config.toml incomplete - repairing provider settings"
    if (-not $hasModel)    { $content = "model = `"auto`"`n" + $content }
    if (-not $hasProvider) { $content = "model_provider = `"freellmapi`"`n" + $content }
    if (-not $hasBlock) {
        $block = "[model_providers.freellmapi]`nname = `"FreeLLMAPI`"`nbase_url = `"http://127.0.0.1:31415/v1`"`nwire_api = `"responses`"`nenv_key = `"FREELLMAPI_API_KEY`"`nrequires_openai_auth = false`n"
        $content = $content.TrimEnd() + "`n`n" + $block
    }
    Set-Content -LiteralPath $ConfigPath -Value $content -Encoding UTF8
    Write-Log "config.toml repaired"
}

Write-Log "FreeLLMAPI watcher started (interval ${IntervalSec}s)"
while ($true) {
    try {
        Ensure-Config
        if ((Ensure-Proxy) -and -not (Test-Api)) {
            Write-Log "API not responding - proxy restart"
            Get-Process FreeLLMAPI -ErrorAction SilentlyContinue | Stop-Process -Force
            Start-Sleep -Seconds 2
            Ensure-Proxy | Out-Null
        }
    } catch {
        Write-Log ("Watch loop error: " + $_.Exception.Message)
    }
    Start-Sleep -Seconds $IntervalSec
}
