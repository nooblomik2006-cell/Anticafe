@echo off
setlocal
cd /d "%~dp0"
where java >nul 2>nul
if errorlevel 1 (
    echo Не найден Java 16. Установите 64-разрядный JDK 16 и повторите запуск.
    exit /b 1
)
java -version
java -jar "dist\anticafe.jar"
endlocal
