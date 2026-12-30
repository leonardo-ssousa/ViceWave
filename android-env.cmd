@echo off
if exist "%~dp0.tools\jdk17.0.21_1\bin\java.exe" set "JAVA_HOME=%~dp0.tools\jdk17.0.21_1"
if exist "%~dp0.tools\sdk\platform-tools\adb.exe" set "ANDROID_HOME=%~dp0.tools\sdk"
if exist "%~dp0.tools\gradle\" set "GRADLE_USER_HOME=%~dp0.tools\gradle"
if exist "%~dp0.tools\avd\" set "ANDROID_AVD_HOME=%~dp0.tools\avd"
set "PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%ANDROID_HOME%\emulator;%ANDROID_HOME%\cmdline-tools\latest\bin;%PATH%"
if not "%~1"=="" call %*
