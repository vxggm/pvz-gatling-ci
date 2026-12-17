@echo off
setlocal EnableExtensions DisableDelayedExpansion
set "root=%~dp0"
if not exist "%root%main.pak64" (
  echo Place the matching main.pak64 next to play.cmd. >&2
  exit /b 1
)
set "native=%PROCESSOR_ARCHITECTURE%"
if defined PROCESSOR_ARCHITEW6432 set "native=%PROCESSOR_ARCHITEW6432%"
set "arch="
set "backend="
if /i "%native%"=="AMD64" set "arch=x64"
if /i "%native%"=="ARM64" set "arch=arm64"
if not defined arch (
  echo Unsupported CPU architecture: %native%. >&2
  exit /b 1
)

set "PVZ_BASS_DLL=%root%dll\%arch%\bass.dll"
set "PVZ_DFU_DLL=%root%dll\%arch%\pvz_dfu.dll"
set "PATH=%root%dll\%arch%;%PATH%"
if not defined PVZ_APPDATA_DIR set "PVZ_APPDATA_DIR=%root%data"

if "%~1"=="" goto auto
if /i "%~1"=="--vulkan13" set "backend=vulkan13"
if /i "%~1"=="--vulkan10" set "backend=vulkan10"
if /i "%~1"=="--opengl" set "backend=opengl"
if defined backend goto launch
echo Unrecognized launch option. >&2
exit /b 2

:auto
for %%B in (vulkan13 vulkan10 opengl) do (
  call :probe %%B
  if not errorlevel 1 (
    set "backend=%%B"
    goto launch
  )
)
echo No compatible renderer could start on %arch%. >&2
exit /b 1

:launch
set "engine=%root%bin\%arch%\%backend%"
if not exist "%engine%\pvz_perf.exe" (
  echo Renderer %backend% is unavailable on %arch%. >&2
  exit /b 1
)
if not exist "%engine%\main.pak64" (
  mklink /H "%engine%\main.pak64" "%root%main.pak64" >nul
  if errorlevel 1 exit /b 1
)
pushd "%engine%" || exit /b 1
start "" /wait "pvz_perf.exe"
set "result=%ERRORLEVEL%"
popd
exit /b %result%

:probe
set "engine=%root%bin\%arch%\%~1"
if not exist "%engine%\pvz_perf.exe" exit /b 1
pushd "%engine%" || exit /b 1
rem The child inherits the error mode, so missing DLLs and unsupported Windows APIs cannot open system dialogs.
powershell.exe -NoProfile -NonInteractive -Command ^
  "$ErrorActionPreference = 'Stop';" ^
  "Add-Type -Namespace Pvz -Name NativeMethods -MemberDefinition '[System.Runtime.InteropServices.DllImport(\"kernel32.dll\")] public static extern uint SetErrorMode(uint mode);';" ^
  "[void][Pvz.NativeMethods]::SetErrorMode(0x8003);" ^
  "$info = New-Object System.Diagnostics.ProcessStartInfo; $info.FileName = Join-Path $env:engine 'pvz_perf.exe';" ^
  "$info.Arguments = '--probe-renderer'; $info.UseShellExecute = $false;" ^
  "$process = [System.Diagnostics.Process]::Start($info); if (!$process.WaitForExit(15000)) { $process.Kill(); exit 1 };" ^
  "if ($process.ExitCode -ne 0) { exit 1 }; exit 0" >nul 2>&1
set "result=%ERRORLEVEL%"
popd
exit /b %result%
