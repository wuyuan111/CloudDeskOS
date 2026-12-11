@echo off
chcp 65001 >nul
setlocal
rem ===== CloudDesk OS full clean build =====
rem ASCII-only on purpose: cmd breaks on UTF-8 Chinese in batch files.

set ROOT=%~dp0
set CLASSES=%ROOT%web\WEB-INF\classes
set SERVLET_JAR=D:\java\apache-tomcat-9.0.118-windows-x64\lib\servlet-api.jar
set LIBS=%ROOT%web\WEB-INF\lib\*

if not exist "%ROOT%src" (
  echo [FAIL] src directory not found: %ROOT%src
  exit /b 1
)

echo [1/3] cleaning classes ...
if exist "%CLASSES%" rmdir /s /q "%CLASSES%"
mkdir "%CLASSES%" 2>nul
if not exist "%CLASSES%" (
  echo [FAIL] cannot create %CLASSES%
  exit /b 1
)

echo [2/3] collecting sources ...
dir /s /b "%ROOT%src\*.java" > "%TEMP%\cd_sources.txt"
if errorlevel 1 (
  echo [FAIL] no java sources found
  exit /b 1
)

echo [3/3] compiling ...
javac -encoding UTF-8 -sourcepath "%ROOT%src" -cp "%SERVLET_JAR%;%LIBS%" -d "%CLASSES%" @"%TEMP%\cd_sources.txt"
if errorlevel 1 (
  echo [FAIL] javac failed - classes directory is incomplete
  echo        restore from a backup before restarting the server
  exit /b 1
)

echo.
echo BUILD-OK  classes=%CLASSES%
endlocal
exit /b 0
