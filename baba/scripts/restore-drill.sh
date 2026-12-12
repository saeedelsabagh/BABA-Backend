#!/usr/bin/env bash
set -euo pipefail

# Restored data stays in a disposable, network-isolated tmpfs container.
backend=${BABA_BACKEND_CONTAINER:-baba-backend-1}
image=${BABA_RESTORE_MYSQL_IMAGE:-mysql:8.4}
tmpfs_size=${BABA_RESTORE_TMPFS_SIZE:-2g}
name="baba-restore-drill-$$"
result='RESTORE_FAIL'
started=0

finish() {
  code=$?
  trap - EXIT
  if (( started )); then docker rm -f "$name" >/dev/null 2>&1 || true; fi
  if [[ -n ${TELEGRAM_BOT_TOKEN:-} && -n ${TELEGRAM_CHAT_ID:-} ]]; then
    printf 'url = "https://api.telegram.org/bot%s/sendMessage"\n' "$TELEGRAM_BOT_TOKEN" | \
    curl --config - --silent --show-error --fail --max-time 15 -o /dev/null \
      --data-urlencode "chat_id=$TELEGRAM_CHAT_ID" \
      --data-urlencode "text=BABA $result" ||
      printf 'Telegram restore notice failed\n' >&2
  else
    printf 'Telegram restore notice not configured\n' >&2
  fi
  printf '%s\n' "$result"
  exit "$code"
}
trap finish EXIT

backup=$(docker exec "$backend" sh -c '
  for file in /app/backups/baba-*.sql.gz.enc; do
    test -f "$file" && basename "$file"
  done
  :
' | sort -r | head -1)
[[ $backup =~ ^baba-[0-9]{8}T[0-9]{6}Z-[0-9a-f]{32}\.sql\.gz\.enc$ ]] ||
  { result='RESTORE_FAIL: no encrypted backup'; exit 1; }

docker run -d --rm --name "$name" --network none --cpus 1 \
  --tmpfs "/var/lib/mysql:rw,size=$tmpfs_size" \
  --tmpfs "/tmp:rw,size=$tmpfs_size" \
  -e MYSQL_ALLOW_EMPTY_PASSWORD=yes -e MYSQL_DATABASE=baba_restore_test \
  "$image" >/dev/null
started=1

ready=0
for attempt in {1..60}; do
  if docker exec "$name" mysql -uroot -N -D baba_restore_test -e 'SELECT 1' >/dev/null 2>&1; then ready=1; break; fi
  sleep 2
done
(( ready )) || { result='RESTORE_FAIL: temporary MySQL did not start'; exit 1; }

# Complete authenticated decryption before executing any SQL.
docker exec "$backend" java -cp /app/backup-crypto.jar com.baba.backup.BackupCrypto \
  decrypt "/app/backups/$backup" |
  docker exec -i "$name" sh -c 'cat > /tmp/backup.sql.gz'
docker exec "$name" cat /tmp/backup.sql.gz | gzip -t

manifest=$(docker exec "$name" cat /tmp/backup.sql.gz | gzip -cd | awk '
  /^CREATE TABLE `/ { split($0, parts, "`"); tables[parts[2]]=1 }
  /^INSERT INTO `/ { split($0, parts, "`"); rows[parts[2]]++ }
  END { for (table in tables) print table " " rows[table]+0 }
' | sort)
[[ -n $manifest ]] || { result='RESTORE_FAIL: no tables in dump'; exit 1; }

docker exec "$name" cat /tmp/backup.sql.gz | gzip -cd |
  docker exec -i "$name" mysql -uroot baba_restore_test
expected_tables=$(printf '%s\n' "$manifest" | wc -l)
actual_tables=$(docker exec "$name" mysql -uroot -N -D baba_restore_test -e 'SHOW TABLES' | wc -l)
[[ $expected_tables -eq $actual_tables ]] ||
  { result="RESTORE_FAIL: tables $actual_tables/$expected_tables"; exit 1; }

total_rows=0
while read -r table expected_rows; do
  [[ $table =~ ^[A-Za-z0-9_]+$ && $expected_rows =~ ^[0-9]+$ ]] ||
    { result='RESTORE_FAIL: invalid table manifest'; exit 1; }
  actual_rows=$(docker exec "$name" mysql -uroot -N -D baba_restore_test \
    -e "SELECT COUNT(*) FROM \`$table\`")
  [[ $actual_rows == "$expected_rows" ]] ||
    { result="RESTORE_FAIL: row count mismatch in $table"; exit 1; }
  total_rows=$((total_rows + actual_rows))
done <<< "$manifest"

result="RESTORE_OK: $backup tables=$actual_tables rows=$total_rows"
