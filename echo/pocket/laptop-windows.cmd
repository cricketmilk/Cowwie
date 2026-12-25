@echo off
rem Double-click to make this Windows laptop the room. Asks for administrator rights.
rem To choose the Wi-Fi name and password:  laptop-windows.cmd "MIDNIGHT LINK" "saymidnight"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0laptop-windows.ps1" -Name "%~1" -Password "%~2"
