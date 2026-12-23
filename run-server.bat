@echo off
setlocal

set "ROOT=%~dp0"

if not defined JAVA_HOME (
    echo ERROR: Set JAVA_HOME to a JDK 14 or later.
    pause
    exit /b 1
)

set "JAVA=%JAVA_HOME%\bin\java.exe"
if not exist "%JAVA%" (
    echo ERROR: Java runtime not found: "%JAVA%"
    pause
    exit /b 1
)

if not exist "%ROOT%dist\WordleServer.jar" (
    echo ERROR: Server JAR not found. Run build-jars.bat first.
    pause
    exit /b 1
)

pushd "%ROOT%"
"%JAVA%" -jar "%ROOT%dist\WordleServer.jar"
set "RESULT=%ERRORLEVEL%"
popd

if not "%RESULT%"=="0" pause
exit /b %RESULT%
