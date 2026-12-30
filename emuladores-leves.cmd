@echo off
setlocal
cd /d "%~dp0"
call android-env.cmd
if /i "%~1"=="play" goto play
start "ViceWave33" "%ANDROID_HOME%\emulator\emulator.exe" -avd ViceWave33 -port 5580 -no-snapshot -gpu host -cores 2 -memory 2048 -skin 896x504 -no-boot-anim
if /i "%~1"=="wave" exit /b
:play
start "VicePlay33" "%ANDROID_HOME%\emulator\emulator.exe" -avd VicePlay33 -port 5582 -no-snapshot -gpu host -cores 2 -memory 2048 -skin 896x504 -no-boot-anim
