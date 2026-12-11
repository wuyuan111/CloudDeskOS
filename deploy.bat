@echo off
chcp 65001 >nul
setlocal EnableExtensions
rem ===== CloudDesk OS build + deploy =====
rem ASCII-only on purpose: cmd breaks on UTF-8 Chinese in batch files.
rem
rem Usage:
rem   deploy.bat              build, sync web -> Tomcat, restart Tomcat
rem   deploy.bat /norestart   build, sync only (restart manually later)
rem
rem Never touches WEB-INF\uploads (user files live on disk, not in source).

set ROOT=%~dp0
if "%ROOT:~-1%"=="\" set ROOT=%ROOT:~0,-1%

set SRC=%ROOT%\web
if "%CATALINA_HOME%"=="" set CATALINA_HOME=D:\java\apache-tomcat-9.0.118-windows-x64
set DEP=%CATALINA_HOME%\webapps\clouddesk

if not exist "%SRC%\WEB-INF\web.xml" (
  echo [FAIL] source web dir not found: %SRC%
  exit /b 1
)
if not exist "%DEP%\WEB-INF" (
  echo [FAIL] deploy dir not found: %DEP%
  echo        set CATALINA_HOME or edit the default above
  exit /b 1
)

echo [1/4] build ...
call "%ROOT%\build.bat"
if errorlevel 1 (
  echo [FAIL] build failed - nothing was deployed
  exit /b 2
)

for /f %%i in ('powershell -NoProfile -Command "Get-Date -Format yyyyMMdd-HHmmss"') do set STAMP=%%i
for %%I in ("%ROOT%\..") do set PARENT=%%~fI
set BACKUP=%PARENT%\CloudDeskOS-deploy-backup-%STAMP%

echo [2/4] backup deploy -^> %BACKUP%
robocopy "%DEP%" "%BACKUP%" /MIR /XD "%DEP%\WEB-INF\uploads" /R:1 /W:1 /NFL /NDL /NP /NJH /NJS
if errorlevel 8 (
  echo [FAIL] backup failed - nothing was deployed
  exit /b 3
)

echo [3/4] sync web -> %DEP%
robocopy "%SRC%" "%DEP%" /MIR /XD "%SRC%\WEB-INF\uploads" "%DEP%\WEB-INF\uploads" /R:1 /W:1 /NFL /NDL /NP /NJH /NJS
if errorlevel 8 (
  echo [FAIL] robocopy failed - deploy dir may be half-synced
  echo        restore from %BACKUP%
  exit /b 4
)

if /i "%~1"=="/norestart" (
  echo [4/4] skipped restart ^(/norestart^)
  echo DEPLOY-OK  sync only, restart Tomcat yourself
  exit /b 0
)

echo [4/4] restart Tomcat ...
call "%CATALINA_HOME%\bin\shutdown.bat" >nul 2>&1
rem give the old JVM a few seconds to release 8080
ping -n 6 127.0.0.1 >nul
start "Tomcat clouddesk" "%CATALINA_HOME%\bin\startup.bat"

echo.
echo DEPLOY-OK  %SRC% -^> %DEP%
echo backup:    %BACKUP%
echo check:     http://127.0.0.1:8080/clouddesk/
endlocal
exit /b 0
