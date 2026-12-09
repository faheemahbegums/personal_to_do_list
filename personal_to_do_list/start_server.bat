@echo off
setlocal
cd /d "%~dp0"
set "JDK_BIN=C:\Users\fahim\.p2\pool\plugins\org.eclipse.justj.openjdk.hotspot.jre.full.win32.x86_64_21.0.12.v20260801-1229\jre\bin"

if not exist out mkdir out
echo Compiling BlossomHeart Java JDBC + MySQL server...
"%JDK_BIN%\javac.exe" -encoding UTF-8 -d out -cp "lib\mysql-connector-j-26.10.0.jar" src\com\hearttodo\config\*.java src\com\hearttodo\util\*.java src\com\hearttodo\db\*.java src\com\hearttodo\dao\*.java src\com\hearttodo\server\*.java
if errorlevel 1 (
  echo Compilation failed.
  pause
  exit /b 1
)

echo Starting BlossomHeart on http://localhost:8080 ...
"%JDK_BIN%\java.exe" -cp "out;lib\mysql-connector-j-26.10.0.jar" com.hearttodo.server.MainServer
pause
