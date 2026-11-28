@echo off
setlocal
cd /d "%~dp0"
set "ES_BUILD_ARGS="
:arguments
if "%~1"=="" goto build
if /i "%~1"=="nobump" goto next
if /i "%~1"=="ci" (
  set "ES_BUILD_ARGS=%ES_BUILD_ARGS% -CI"
  goto next
)
if /i "%~1"=="skiptests" (
  set "ES_BUILD_ARGS=%ES_BUILD_ARGS% -SkipTests"
  goto next
)
if /i "%~1"=="offline" (
  set "ES_BUILD_ARGS=%ES_BUILD_ARGS% -Offline"
  goto next
)
echo Unknown argument: %~1
echo Usage: build_all_jars.bat [nobump] [ci] [skiptests] [offline]
exit /b 2
:next
shift
goto arguments
:build
rem Versions change only through scripts\bump-build.ps1, never implicitly.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\build.ps1" %ES_BUILD_ARGS%
exit /b %ERRORLEVEL%
