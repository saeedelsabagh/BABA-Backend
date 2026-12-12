@echo off
set BUCKET=YOUR_BUCKET_NAME
set DEST=D:\baba-backups
set REMOTE=r2

if not exist "%DEST%" mkdir "%DEST%"

rclone copy "%REMOTE%:%BUCKET%/backups/full" "%DEST%" --ignore-existing --include "baba-*.sql.gz.enc" --retries 3 --log-file "%DEST%\pull.log" --log-level INFO
if errorlevel 1 exit /b 1

rclone check "%REMOTE%:%BUCKET%/backups/full" "%DEST%" --download --one-way --include "baba-*.sql.gz.enc" --log-file "%DEST%\pull.log" --log-level INFO
if errorlevel 1 (
  rclone copy "%REMOTE%:%BUCKET%/backups/full" "%DEST%" --ignore-times --include "baba-*.sql.gz.enc" --retries 3 --log-file "%DEST%\pull.log" --log-level INFO
  if errorlevel 1 exit /b 1
  rclone check "%REMOTE%:%BUCKET%/backups/full" "%DEST%" --download --one-way --include "baba-*.sql.gz.enc" --log-file "%DEST%\pull.log" --log-level INFO
)

exit /b %ERRORLEVEL%
