# BABA full MySQL backups

Backups are **disabled by default**. This feature creates complete logical database dumps with `mysqldump`, compresses them to `.sql.gz`, keeps a local copy, and uploads the same file to a private Cloudflare R2 bucket. It does not provide point-in-time recovery.

## Configure

Set these environment variables on the backend process (or in the ignored `.env.baba.properties` as Spring properties). Keep credentials out of Git and never expose the R2 bucket publicly.

| Variable | Purpose | Default |
| --- | --- | --- |
| `BABA_BACKUP_ENABLED` | Enable scheduled and manual backups | `false` |
| `MYSQLDUMP_PATH` | Absolute path to the `mysqldump` executable | Required when enabled |
| `BABA_BACKUP_DIR` | Local backup directory; use a protected persistent volume | `backups` |
| `BABA_BACKUP_CRON` | Spring six-field cron expression | `0 0 3 * * *` |
| `BABA_BACKUP_ZONE` | Time zone for the schedule | `Africa/Cairo` |
| `BABA_BACKUP_RETENTION` | Number of successful backups to keep in **each** location | `7` |
| `BABA_BACKUP_TIMEOUT_MINUTES` | Maximum dump process duration | `30` |
| `R2_ENDPOINT` | Account endpoint, e.g. `https://<account-id>.r2.cloudflarestorage.com` | Required |
| `R2_ACCESS_KEY_ID` | R2 S3 API token access key | Required |
| `R2_SECRET_ACCESS_KEY` | R2 S3 API token secret | Required |
| `R2_BUCKET_NAME` | Private R2 bucket | `baba` |
| `R2_REGION` | R2 signing region | `auto` |

The existing MySQL JDBC URL, username, and password are reused. The R2 token needs object read/write/delete/list permissions for this bucket. Do not enable an R2 public development URL or public custom domain. The app does not set public object ACLs.

Examples: `MYSQLDUMP_PATH=/usr/bin/mysqldump` on Linux or `MYSQLDUMP_PATH=C:\\Program Files\\MySQL\\MySQL Server 8.0\\bin\\mysqldump.exe` on Windows. Set `BABA_BACKUP_DIR` to a persistent path outside the Git repository in production. The backend OS account needs write access there.

## Run and inspect

The scheduler starts daily at 03:00 in `BABA_BACKUP_ZONE` by default. Only one job runs at a time, including across app instances that use the same MySQL server. To run manually, send `POST /api/admin/backups` with an ADMIN bearer token. Check `GET /api/admin/backups/status` for the most recent result. Both endpoints are ADMIN-only. An in-progress duplicate returns HTTP 409. The status endpoint returns HTTP 204 before any run in the current process.

`RUNNING` means a job is active. `SUCCESS` means local and R2 copies were verified. `PARTIAL` means a valid local file remains in `pending/` but cloud upload or local finalization failed. `FAILED` means the dump/validation failed; old backups remain. Retention errors are reported in the successful result and logs, and the next successful run retries cleanup. Status is kept in memory and resets when the app restarts.

Successful local files are in `BABA_BACKUP_DIR`; partial backups are in its `pending/` subdirectory. Successful R2 data objects are under `backups/full/`, with verification markers under `backups/verified/`. Unmarked uploads are excluded from retention. Large files use multipart upload; incomplete multipart uploads are aborted. Legacy objects are marked only when a matching completed local file exists. Only names matching `baba-YYYYMMDDTHHMMSSZ-<32 lowercase hex>.sql.gz` are eligible for cleanup. After a successful upload and verification, local and R2 cleanup each keep the newest configured count. They run independently, so failure in one does not block the other. Partial local backups are never removed automatically; inspect and remove them manually after recovery.

## Restore from a local file

Stop application writes. Create an empty target MySQL database first; use a **separate database** for a restoration test. The dump contains table definitions and data, but no `CREATE DATABASE` or `USE` command.

Linux or Git Bash:

```sh
gzip -dc baba-YYYYMMDDTHHMMSSZ-<id>.sql.gz | mysql -h HOST -u USER -p TARGET_DATABASE
```

Windows PowerShell with 7-Zip installed:

```powershell
7z x .\baba-YYYYMMDDTHHMMSSZ-<id>.sql.gz -o. -y
cmd /c 'mysql -h HOST -u USER -p TARGET_DATABASE < baba-YYYYMMDDTHHMMSSZ-<id>.sql'
```

The `mysql` command prompts for the password. Avoid putting passwords in shell history. Remove the expanded SQL file securely when done.

## Download from R2 and restore

Use a private S3 API token and the AWS CLI. Set `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, and `AWS_DEFAULT_REGION=auto` in your shell. List backups and download the selected object:

```sh
aws --endpoint-url "$R2_ENDPOINT" s3api list-objects-v2 --bucket baba --prefix backups/full/
aws --endpoint-url "$R2_ENDPOINT" s3api get-object --bucket baba --key 'backups/full/baba-YYYYMMDDTHHMMSSZ-<id>.sql.gz' backup.sql.gz
gzip -dc backup.sql.gz | mysql -h HOST -u USER -p TARGET_DATABASE
```

On Windows PowerShell, use `aws --endpoint-url $env:R2_ENDPOINT s3api get-object --bucket baba --key 'backups/full/baba-YYYYMMDDTHHMMSSZ-<id>.sql.gz' backup.sql.gz`, then run `7z x .\backup.sql.gz -o. -y` and `cmd /c 'mysql -h HOST -u USER -p TARGET_DATABASE < backup.sql'`.

## Restoration test

1. Select the newest successful local file or download its matching R2 object.
2. Create a disposable empty database, e.g. `baba_restore_test`. Never test against the live `baba` database.
3. Restore into that database using the commands above.
4. Verify expected tables and representative row counts, and run application read-only smoke checks against the disposable database.
5. Drop the disposable database after verification. Record the backup filename, date, and test result outside the application.
