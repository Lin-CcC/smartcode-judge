$ErrorActionPreference = 'SilentlyContinue'
Get-CimInstance Win32_Process | Select-Object Name, ProcessId, ParentProcessId |
  ConvertTo-Json -Compress
