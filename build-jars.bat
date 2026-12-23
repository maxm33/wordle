@echo off
setlocal

set "ROOT=%~dp0"
set "BUILD_DIR=%ROOT%build\jars"
set "CLASSES=%BUILD_DIR%\classes"
set "SOURCES=%BUILD_DIR%\sources.txt"
set "DIST=%ROOT%dist"
set "GSON=%ROOT%lib\gson-2.10.1.jar"

if defined JAVA_HOME (
    set "JAVAC=%JAVA_HOME%\bin\javac.exe"
    set "JAR=%JAVA_HOME%\bin\jar.exe"
) else (
    set "JAVAC=javac"
    set "JAR=jar"
)

if not exist "%GSON%" (
    echo ERROR: Gson dependency not found: "%GSON%"
    exit /b 1
)

"%JAVAC%" -version >nul 2>&1
if errorlevel 1 (
    echo ERROR: JDK 14 or later is required. Set JAVA_HOME or add javac to PATH.
    exit /b 1
)

"%JAR%" --version >nul 2>&1
if errorlevel 1 (
    echo ERROR: JDK jar tool not found. Set JAVA_HOME or add jar to PATH.
    exit /b 1
)

if exist "%BUILD_DIR%" rmdir /s /q "%BUILD_DIR%"
if errorlevel 1 (
    echo ERROR: Could not clean the build directory.
    exit /b 1
)
if not exist "%CLASSES%" mkdir "%CLASSES%"
if not exist "%DIST%" mkdir "%DIST%"

pushd "%ROOT%"
if errorlevel 1 goto :failed
(for %%F in (src\*.java) do echo "src/%%~nxF") > "%SOURCES%"
"%JAVAC%" --release 14 -cp "%GSON%" -d "%CLASSES%" @"%SOURCES%"
set "COMPILE_STATUS=%ERRORLEVEL%"
popd
if not "%COMPILE_STATUS%"=="0" goto :failed

(
    echo Main-Class: src.Server
    echo Class-Path: ../lib/gson-2.10.1.jar
    echo.
) > "%BUILD_DIR%\server.mf"

(
    echo Main-Class: src.Client
    echo Class-Path: ../lib/gson-2.10.1.jar
    echo.
) > "%BUILD_DIR%\client.mf"

"%JAR%" --create --file "%DIST%\WordleServer.jar" --manifest "%BUILD_DIR%\server.mf" -C "%CLASSES%" src
if errorlevel 1 goto :failed

"%JAR%" --create --file "%DIST%\WordleClient.jar" --manifest "%BUILD_DIR%\client.mf" -C "%CLASSES%" src -C "%ROOT%." fonts
if errorlevel 1 goto :failed

echo Created:
echo   "%DIST%\WordleServer.jar"
echo   "%DIST%\WordleClient.jar"
exit /b 0

:failed
echo ERROR: JAR build failed.
exit /b 1
