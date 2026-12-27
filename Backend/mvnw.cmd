@echo off
@rem ScopeWing Maven Wrapper launcher (Windows)
@rem Downloads Apache Maven 3.9.9 into %USERPROFILE%\.m2\wrapper if absent.
setlocal enabledelayedexpansion

set "SCRIPT_DIR=%~dp0"
set "MVN_VERSION=3.9.9"
set "DIST_URL=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/%MVN_VERSION%/apache-maven-%MVN_VERSION%-bin.zip"
set "WRAPPER_HOME=%USERPROFILE%\.m2\wrapper\dists\apache-maven-%MVN_VERSION%"
set "MVN_BIN=%WRAPPER_HOME%\apache-maven-%MVN_VERSION%\bin\mvn.cmd"

if not exist "%MVN_BIN%" (
    echo Downloading Apache Maven %MVN_VERSION%...
    if not exist "%WRAPPER_HOME%" mkdir "%WRAPPER_HOME%"
    set "ZIP_FILE=!WRAPPER_HOME!\apache-maven-!MVN_VERSION!-bin.zip"
    where curl.exe >nul 2>&1
    if not errorlevel 1 (
        curl.exe -fsSL "!DIST_URL!" -o "!ZIP_FILE!"
        if not errorlevel 1 (
            powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; Expand-Archive -Path '!ZIP_FILE!' -DestinationPath '!WRAPPER_HOME!' -Force; Remove-Item '!ZIP_FILE!' -Force"
        )
    ) else (
        powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -Uri '!DIST_URL!' -OutFile '!ZIP_FILE!'; Expand-Archive -Path '!ZIP_FILE!' -DestinationPath '!WRAPPER_HOME!' -Force; Remove-Item '!ZIP_FILE!' -Force"
    )
    if errorlevel 1 (
        echo Failed to download Maven %MVN_VERSION%. Check network access or install Maven manually.
        exit /b 1
    )
)

call "%MVN_BIN%" -f "%SCRIPT_DIR%pom.xml" %*
exit /b %ERRORLEVEL%
