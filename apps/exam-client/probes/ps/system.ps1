$ErrorActionPreference = 'SilentlyContinue'
$os = Get-CimInstance Win32_OperatingSystem
$cs = Get-CimInstance Win32_ComputerSystem
[pscustomobject]@{
  osVersion = "$($os.Caption) $($os.Version)"
  model = [string]$cs.Model
} | ConvertTo-Json -Compress
