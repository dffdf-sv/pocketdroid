@echo off
setlocal
set VERSION=9.2.1
if not defined GRADLE_USER_HOME set GRADLE_USER_HOME=%USERPROFILE%\.gradle
set BASE=%GRADLE_USER_HOME%\pocketdroid
set INSTALL=%BASE%\gradle-%VERSION%
set GRADLE=%INSTALL%\bin\gradle.bat
if not exist "%GRADLE%" (
  if not exist "%BASE%" mkdir "%BASE%"
  set ZIP=%BASE%\gradle-%VERSION%-bin.zip
  echo Downloading Gradle %VERSION%...
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-%VERSION%-bin.zip' -OutFile '%BASE%\gradle-%VERSION%-bin.zip'; $sha=[System.Security.Cryptography.SHA256]::Create(); $h=([BitConverter]::ToString($sha.ComputeHash([IO.File]::ReadAllBytes('%BASE%\gradle-%VERSION%-bin.zip')))).Replace('-','').ToLower(); $sha.Dispose(); if ($h -ne '72f44c9f8ebcb1af43838f45ee5c4aa9c5444898b3468ab3f4af7b6076c5bc3f') { throw 'Gradle archive checksum mismatch' }; Add-Type -AssemblyName System.IO.Compression.FileSystem; if ([System.IO.Directory]::Exists('%INSTALL%')) { [System.IO.Directory]::Delete('%INSTALL%', $true) }; [System.IO.Compression.ZipFile]::ExtractToDirectory('%BASE%\gradle-%VERSION%-bin.zip', '%BASE%')"
  if errorlevel 1 exit /b 1
)
pushd "%~dp0"
call "%GRADLE%" %*
set "EXIT_CODE=%ERRORLEVEL%"
popd
exit /b %EXIT_CODE%
