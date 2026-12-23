@echo off
setlocal

set "ROOT=%~dp0"

if not defined JAVA_HOME (
    echo ERROR: Set JAVA_HOME to a JDK 14 or later.
    pause
    exit /b 1
)

set "JAVA=%JAVA_HOME%\bin\javaw.exe"
if not exist "%JAVA%" (
    echo ERROR: Java runtime not found: "%JAVA%"
    pause
    exit /b 1
)

if not exist "%ROOT%dist\WordleClient.jar" (
    echo ERROR: Client JAR not found. Run build-jars.bat first.
    pause
    exit /b 1
)

start "" /D "%ROOT%" "%JAVA%" -jar "%ROOT%dist\WordleClient.jar"
exit /b 0
