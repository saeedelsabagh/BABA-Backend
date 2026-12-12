@echo off
set SCRIPT=%~dp0pull.bat

schtasks /Create /TN "BabaBackupPullDaily" /SC DAILY /ST 03:00 /TR "\"%SCRIPT%\"" /F
schtasks /Create /TN "BabaBackupPullLogon" /SC ONLOGON /TR "\"%SCRIPT%\"" /F

pause
