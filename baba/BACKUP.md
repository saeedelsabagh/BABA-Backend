# BABA full MySQL backups

Backups are **disabled by default**. This feature creates complete logical database dumps with `mysqldump`, compresses and encrypts new backups to `.sql.gz.enc`, keeps a local copy, and uploads the same encrypted file to a private Cloudflare R2 bucket. It does not provide point-in-time recovery.

## Configure

Set these environment variables on the backend process (or in the ignored `.env.baba.properties` as Spring properties). Keep credentials out of Git and never expose the R2 bucket publicly.

| Variable | Purpose | Default |
| --- | --- | --- |
| `BABA_BACKUP_ENABLED` | Enable scheduled and manual backups | `false` |
| `MYSQLDUMP_PATH` | Absolute path to the `mysqldump` executable | Required when enabled |
| `BABA_BACKUP_DIR` | Local backup directory; use a protected persistent volume | `backups` |
| `BABA_BACKUP_CRON` | Spring six-field cron expression | `0 0 23 * * *` |
| `BABA_BACKUP_SCHEDULE_ENABLED` | Enable scheduled backups only after a successful manual backup and restore test | `false` |
| `BABA_BACKUP_MANAGEMENT_ENABLED` | Enable admin device/download APIs after applying `backup-management-schema.sql` | `false` |
| `BABA_BACKUP_ZONE` | Time zone for the schedule | `Africa/Cairo` |
| `BABA_BACKUP_RETENTION` | Number of successful backups to keep in **each** location | `7` |
| `BABA_BACKUP_TIMEOUT_MINUTES` | Maximum dump process duration | `30` |
| `BABA_BACKUP_AES_KEY` | Base64 encoding of one random 32-byte AES key; required when backups are enabled | Required |
| `BABA_BACKUP_RETRY_INTERVAL` | Retry pending uploads and check for missed backups | `PT1H` |
| `BABA_BACKUP_TELEGRAM_ENABLED` | Enable backup and stale-backup Telegram notices | `false` |
| `TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID` | Telegram destination for app notices and the weekly restore drill | Required for notices |
| `R2_ENDPOINT` | Account endpoint, e.g. `https://<account-id>.r2.cloudflarestorage.com` | Required |
| `R2_ACCESS_KEY_ID` | R2 S3 API token access key | Required |
| `R2_SECRET_ACCESS_KEY` | R2 S3 API token secret | Required |
| `R2_BUCKET_NAME` | Private R2 bucket | `baba` |
| `R2_REGION` | R2 signing region | `auto` |

The existing MySQL JDBC URL, username, and password are reused. The R2 token needs object read/write/delete/list permissions for this bucket. Do not enable an R2 public development URL or public custom domain. The app does not set public object ACLs. Generate `BABA_BACKUP_AES_KEY` once with `openssl rand -base64 32`, store a second copy in an offline password manager, and put the value only in the server's ignored `.env` file. Do not rotate or lose the key until every backup made with it has expired and been tested; without that key, encrypted copies cannot be restored. New files use AES-256-GCM with a random nonce and `.sql.gz.enc` suffix. Plaintext SQL and gzip data are streamed into encryption, not saved as a completed backup on disk. Existing `.sql.gz` copies remain readable but **remain unencrypted** until separately migrated or retired after a verified encrypted restore.

The `compose.vps.yaml` stack named `baba` uses the existing `baba_mysql` and `baba_uploads` volumes and adds `baba_backups` at `/app/backups`. Supply the current database and JWT values and any R2 credentials through an untracked environment file. Backup jobs, automatic scheduling, and device-management APIs default to disabled. Existing host-directory backups are not copied into the new volume automatically.

Examples: `MYSQLDUMP_PATH=/usr/bin/mysqldump` on Linux or `MYSQLDUMP_PATH=C:\\Program Files\\MySQL\\MySQL Server 8.0\\bin\\mysqldump.exe` on Windows. Set `BABA_BACKUP_DIR` to a persistent path outside the Git repository in production. The backend OS account needs write access there.

## Run and inspect

The scheduler is disabled by default. After a successful manual backup and disposable-database restore test, set `BABA_BACKUP_SCHEDULE_ENABLED=true`; it then runs daily at 23:00 Africa/Cairo by default. On startup and hourly, it also makes a fresh backup when the most recent successful local copy is older than 26 hours. Pending uploads are retried hourly whenever backups are enabled, even if daily scheduling is disabled. Only one job runs at a time, including across app instances that use the same MySQL server. To run manually, send `POST /api/admin/backups` with an ADMIN bearer token. Include an `Idempotency-Key` header (8–128 letters, digits, `.`, `_`, or `-`) and reuse the same value when retrying that request. The server stores only a hash of this key in the private backup directory. Check `GET /api/admin/backups/status` for the most recent result. Both endpoints are ADMIN-only. A different request during a running job returns HTTP 409; a retry with the same key returns the existing job. The status endpoint returns HTTP 204 before any run in the current process.

`RUNNING` means a job is active. `SUCCESS` means local and R2 copies were verified. `PARTIAL` means a valid local file remains in `pending/` but cloud upload or local finalization failed. `FAILED` means the dump/validation failed; old backups remain. Retention errors are reported in the successful result and logs, and the next successful run retries cleanup. Status is kept in memory and resets when the app restarts.

Successful local files are in `BABA_BACKUP_DIR`; partial backups are in its `pending/` subdirectory. Successful R2 data objects are under `backups/full/`, with verification markers under `backups/verified/`. On startup, hourly, and before a new backup, recovery checks pending files against R2 by size and SHA-256, then marks and finalizes only matching copies. Encrypted files are authenticated and decompressed during local recovery or cloud-only inspection. Cloud-only objects remain unverified without a trusted local copy; invalid objects are also logged. Neither is deleted automatically. Large files use multipart upload; known failed multipart uploads are aborted. Names matching `baba-YYYYMMDDTHHMMSSZ-<32 lowercase hex>.sql.gz[.enc]` are eligible for retention. After a successful upload and verification, local and R2 cleanup each keep the newest configured count. They run independently, so failure in one does not block the other. Partial local backups are never removed automatically; inspect and remove them manually after recovery. Private `requests/` records prevent retries with the same idempotency key from creating another backup, even after a restart; an unresolved request returns `PARTIAL` and needs review before using a new key.

If the response to `CreateMultipartUpload` is lost, the backend cannot know the upload ID and cannot abort that upload directly. Cloudflare R2 buckets have a default lifecycle rule that aborts incomplete multipart uploads seven days after initiation. In the `baba` bucket, check **Settings → Object Lifecycle Rules** and keep an enabled **Abort Incomplete Multipart Uploads** rule covering `backups/full/`. Add that rule if it is missing; use a seven-day expiry, and do not add an object-expiration action to this rule. This cleans unfinished upload parts without deleting completed backup objects or their verification markers.

## Admin backup management

Apply `backup-management-schema.sql` to the BABA MySQL database only after taking a verified backup. It creates only `backup_devices` and `backup_downloads`; it does not alter existing tables or rows. Set `BABA_BACKUP_MANAGEMENT_ENABLED=true` only after applying the SQL. Set frontend `VITE_BACKUP_MANAGEMENT_ENABLED=true` and rebuild only when the backend API is ready. Keep the scheduler disabled until a manual full backup, R2 verification, and disposable-database restoration test succeed.

For VPS Compose, use the existing external `baba-network`; the existing MySQL container must be attached to it. Put `BABA_DB_URL=jdbc:mysql://mysql-baba:3306/baba` and the required database, JWT, and R2 values in the untracked `.env.docker` file, adjusting the database name only if the existing VPS schema differs. Set `BABA_UPLOADS_HOST_DIR` to the absolute path of the **existing** persistent uploads directory in the Compose shell environment, or pass it with `docker compose --env-file .env.docker ...`; `env_file:` alone does not interpolate Compose mount paths. Backups bind to `/opt/backups`. Verify the uploads directory contains the current files, verify `/opt/backups` exists, and grant UID:GID `10001:10001` write access before starting; bind mounts do not inherit image directory ownership. Compose refuses to create missing host paths. No MySQL service, database, or Docker volume is defined here.

The migration preserves device and download history when an admin is deleted: the live `admin_user_id` becomes `NULL`, while immutable `original_admin_user_id` remains for audit. Devices whose admin was deleted cannot authenticate through the existing lookup. The download foreign key restricts deleting a device that still has download history. This SQL is not applied automatically by Docker or Spring Boot.

All endpoints below are under `/api/admin/backups`, require an authenticated ADMIN, and use the existing cookie session and CSRF protection for state-changing requests. `GET /` lists verified R2 backups and whether a matching local copy exists. `POST /devices` registers this browser using an HttpOnly opaque device cookie. `PUT /devices/me` sets `{ "autoDownload": true|false }`. `GET /pending` returns only retained backups not yet completed on this device. `POST /{name}/claim` reserves or returns the current download claim; `GET /{name}/claim` reports that claim's state; `GET /{name}/download` requires the returned claim in `X-BABA-Backup-Claim`; `POST /{name}/complete` records completion only after streaming finished and the browser reports the verified size and SHA-256. Retrying completion with the same claim and checksums succeeds. `DELETE /{name}/claim` releases a failed download and can be retried. A unique database key and claim prevent a completed backup from being downloaded twice on the same registered browser. Clearing browser cookies creates a new device identity.

The frontend polls while an ADMIN has the site open, immediately on return, and saves automatically only after the ADMIN explicitly chooses a writable directory and enables the option. Browser filesystem permission can be revoked or expire; in that case, pending backups stay visible. File System Access API support and HTTPS are required for verified local saves; set `SESSION_COOKIE_SECURE=true` behind HTTPS. Backups older than the 7 retained copies cannot be offered to an admin who was offline longer than the retention window. R2 credentials and object URLs stay on the backend; never expose the bucket publicly.

## Restore from a local file

For a new encrypted file, copy `/app/backup-crypto.jar` and the encrypted backup to a trusted machine with Java 17+, set `BABA_BACKUP_AES_KEY` from the separately stored key, and decrypt into private temporary storage first:

```sh
umask 077
java -cp backup-crypto.jar com.baba.backup.BackupCrypto decrypt backup.sql.gz.enc > backup.sql.gz
gzip -t backup.sql.gz
```

Only after both commands succeed, follow the gzip restore instructions below. Remove the decrypted temporary file after use. Do not pipe decryption directly into a live database: a tampered AES-GCM file must fail authentication before any SQL is executed. The old `.sql.gz` backups use the legacy instructions directly.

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

## Automated weekly restoration test on the new VPS

`scripts/restore-drill.sh` restores the latest completed **encrypted** local backup into a disposable MySQL 8.4 container with no network and tmpfs data. It checks gzip integrity, restores the schema and data, and compares exact per-table row counts to the dump's one-row-per-INSERT statements. The dump writer uses `--skip-extended-insert` for this purpose. It sends only the result, filename, table count, and total row count to Telegram; it never sends customer data. The temporary container is removed on success or failure. Allow enough free memory for `BABA_RESTORE_TMPFS_SIZE` (default `2g`) plus the live database.

After the new image and first encrypted backup have been verified, install and test the timer on the VPS separately:

```sh
install -m 755 scripts/restore-drill.sh /usr/local/sbin/baba-restore-drill
install -m 644 scripts/baba-restore-drill.service scripts/baba-restore-drill.timer /etc/systemd/system/
systemctl daemon-reload
systemd-analyze verify /etc/systemd/system/baba-restore-drill.service /etc/systemd/system/baba-restore-drill.timer
systemctl start baba-restore-drill.service
journalctl -u baba-restore-drill.service -n 30 --no-pager
systemctl enable --now baba-restore-drill.timer
```

The service reads `/root/BABA-deploy/.env` for Telegram settings. It requires the new backend image, `BABA_BACKUP_AES_KEY`, a completed encrypted backup, and Docker access. If the service fails, the weekly timer must not be considered operational. The decrypt command writes gzip only into the temporary container's tmpfs and verifies the encryption tag before SQL is executed.

## R2 deletion protection

Configure Cloudflare R2 **Bucket lock rules** for both `backups/full/` and `backups/verified/`, each with at least seven days of retention. Do this in the Cloudflare dashboard using an account with bucket-configuration permission; do not place that API token on the backend. The app's S3 object-write key can still delete objects after their lock expires, so the lock protects the recent recovery window. The app's count-based cloud cleanup may log a warning if it tries to delete an object before its lock expires. Before treating the deployment as protected, run `scripts/check-r2-lock.sh` with an ephemeral `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`, and `R2_BUCKET_NAME`; it must print `LOCK_OK`. Cloudflare administrators can remove lock rules, so protect that account separately.

`rclone/pull.bat` downloads only encrypted new backups, checks downloaded bytes against R2, and retries a corrupted local copy. Existing unencrypted `.sql.gz` files on the administrator's device are not removed automatically.

## Manual restoration test

1. Select the newest successful local file or download its matching R2 object.
2. Create a disposable empty database, e.g. `baba_restore_test`. Never test against the live `baba` database.
3. Restore into that database using the commands above.
4. Verify expected tables and representative row counts, and run application read-only smoke checks against the disposable database.
5. Drop the disposable database after verification. Record the backup filename, date, and test result outside the application.
