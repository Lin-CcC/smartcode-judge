$ErrorActionPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.Windows.Forms
if (-not ('ScjWin' -as [type])) {
  Add-Type @"
using System;
using System.Runtime.InteropServices;
public class ScjWin {
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern IntPtr GetShellWindow();
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
}
"@
}
$screen = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
$hwnd = [ScjWin]::GetForegroundWindow()
$rect = New-Object ScjWin+RECT
[void][ScjWin]::GetWindowRect($hwnd, [ref]$rect)
$fullscreen = ($rect.Left -le $screen.Left) -and ($rect.Top -le $screen.Top) -and
              ($rect.Right -ge $screen.Right) -and ($rect.Bottom -ge $screen.Bottom)
$shellHwnd = [ScjWin]::GetShellWindow()
$fgCategory = if ($hwnd -ne [IntPtr]::Zero -and $hwnd -ne $shellHwnd) { 'exam' } else { 'other' }
$mySession = (Get-Process -Id $PID).SessionId
$remote = $false
Get-Process -Name explorer | ForEach-Object {
  if ($_.SessionId -ne $mySession) { $remote = $true }
}
[pscustomobject]@{
  fullscreen = [bool]$fullscreen
  monitorCount = [int]([System.Windows.Forms.Screen]::AllScreens.Count)
  foregroundCategory = [string]$fgCategory
  remoteSession = [bool]$remote
} | ConvertTo-Json -Compress
