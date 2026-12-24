@echo off
rem Builds CT Sonnet for all five targets. The jars end up in build\libs
cd /d "%~dp0"
rem These two files moved to src\forge. Remove the old copies if they are still here
if exist "src\main\java\com\velleagle\ctsonnet\CTSonnetConfig.java" del "src\main\java\com\velleagle\ctsonnet\CTSonnetConfig.java"
if exist "src\main\java\com\velleagle\ctsonnet\net\SonnetNetwork.java" del "src\main\java\com\velleagle\ctsonnet\net\SonnetNetwork.java"
echo === Forge 1.20.1 ===
call gradlew.bat build
if errorlevel 1 goto failed
cd versions
echo === NeoForge / Fabric 1.21.1 and 26.3 ===
call gradlew.bat build
if errorlevel 1 goto failed
cd ..
echo.
echo Done. See the build\libs folder.
pause
exit /b 0

:failed
echo.
echo BUILD FAILED. Please send the messages above.
pause
exit /b 1
