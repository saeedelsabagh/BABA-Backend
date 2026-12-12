package com.baba.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class BackupService implements AutoCloseable {
    static final String PREFIX = "backups/full/";
    private static final Pattern NAME = Pattern.compile("baba-\\d{8}T\\d{6}Z-[0-9a-f]{32}\\.sql\\.gz(?:\\.enc)?");
    static boolean isBackupName(String name) { return NAME.matcher(name).matches(); }
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    private static final Duration REQUEST_RECORD_MAX_AGE = Duration.ofDays(30);
    private final BackupSettings settings;
    private final DumpExecutor dumper;
    private final BackupStore store;
    private final BackupLock lock;
    private final BackupNotifier notifier;
    private final boolean catchUpEnabled;
    private final BackupCrypto crypto;
    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "backup-runner");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Result latest;
    private volatile String activeName;
    private final Set<String> inspectedOrphans = ConcurrentHashMap.newKeySet();

    BackupService(BackupSettings settings, DumpExecutor dumper, BackupStore store, BackupLock lock) {
        this(settings, dumper, store, lock, BackupNotifier.NONE);
    }

    BackupService(BackupSettings settings, DumpExecutor dumper, BackupStore store, BackupLock lock, BackupNotifier notifier) {
        this(settings, dumper, store, lock, notifier, false);
    }

    BackupService(BackupSettings settings, DumpExecutor dumper, BackupStore store, BackupLock lock,
                  BackupNotifier notifier, boolean catchUpEnabled) {
        this(settings, dumper, store, lock, notifier, catchUpEnabled, null);
    }

    BackupService(BackupSettings settings, DumpExecutor dumper, BackupStore store, BackupLock lock,
                  BackupNotifier notifier, boolean catchUpEnabled, BackupCrypto crypto) {
        this.settings = settings; this.dumper = dumper; this.store = store; this.lock = lock; this.notifier = notifier;
        this.catchUpEnabled = catchUpEnabled;
        this.crypto = crypto;
    }

    public record Result(String status, Instant startedAt, Instant completedAt, long durationMillis,
                         long sizeBytes, String localFile, String cloudKey, String error) {}

    public Result latest() { return latest; }

    Instant lastSuccessfulBackup() {
        if (!Files.isDirectory(settings.directory())) return null;
        try (var files = Files.list(settings.directory())) {
            return files.map(p -> p.getFileName().toString()).filter(BackupService::isBackupName)
                    .map(name -> Instant.from(TIME.parse(name.substring(5, 21))))
                    .filter(time -> !time.isAfter(Instant.now().plus(Duration.ofMinutes(5))))
                    .max(Comparator.naturalOrder()).orElse(null);
        } catch (IOException | RuntimeException error) {
            log.warn("Could not read the last successful backup time: {}", error.getClass().getSimpleName());
            return null;
        }
    }

    private void notifyFinished(BackupNotice notice) {
        try { notifier.backupFinished(notice); }
        catch (RuntimeException error) { log.warn("Backup notification failed: {}", error.getClass().getSimpleName()); }
    }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void recoverOnStartup() { maintenance(); }

    public void maintenance() {
        if (!running.compareAndSet(false, true)) return;
        try {
            executor.execute(() -> {
                if (catchUpEnabled) { execute(Instant.now(), null, null, true); return; }
                try (AutoCloseable acquired = lock.tryAcquire()) {
                    if (acquired != null) recoverPending();
                } catch (Exception error) {
                    log.warn("Backup recovery unavailable: {}", error.getClass().getSimpleName());
                } finally { running.set(false); }
            });
        } catch (RuntimeException error) { running.set(false); throw error; }
    }

    public Result run() {
        Instant start = Instant.now();
        if (!running.compareAndSet(false, true)) return result("BUSY", start, 0, null, null, "Backup already running");
        return execute(start, null, null);
    }

    public Result start() { return start(null); }

    public synchronized Result start(String requestKey) {
        Instant start = Instant.now();
        String name = null;
        Path requestFile = null;
        boolean reserved = false;
        boolean recordCreated = false;
        try {
            if (requestKey != null) {
                Path requests = settings.directory().resolve("requests");
                Files.createDirectories(requests);
                MysqlDump.privatePermissions(requests);
                requestFile = requests.resolve(hashKey(requestKey));
                if (Files.exists(requestFile)) {
                    name = Files.readString(requestFile).trim();
                    if (!isBackupName(name)) throw new IllegalStateException("Invalid backup request record");
                    if (running.get() && name.equals(activeName))
                        return new Result("RUNNING", start, null, 0, 0, null, PREFIX + name, null);
                    Path local = settings.directory().resolve(name);
                    if (Files.isRegularFile(local, LinkOption.NOFOLLOW_LINKS)) {
                        long size = Files.size(local);
                        try {
                            if (store.describe(PREFIX + name).sizeBytes() == size)
                                return new Result("SUCCESS", start, start, 0, size, local.toString(), PREFIX + name, null);
                        } catch (RuntimeException unavailable) { /* Keep the request; do not create a duplicate. */ }
                    }
                    return new Result("PARTIAL", start, start, 0, 0, null, PREFIX + name,
                            "Previous request is incomplete; inspect backup recovery before retrying with a new key");
                }
            }
            if (!running.compareAndSet(false, true)) return result("BUSY", start, 0, null, null, "Backup already running");
            reserved = true;
            if (requestFile != null) {
                name = newName(start);
                Files.writeString(requestFile, name, StandardOpenOption.CREATE_NEW);
                recordCreated = true;
                MysqlDump.privatePermissions(requestFile);
            }
        } catch (Exception error) {
            if (reserved) running.set(false);
            if (recordCreated) removeRequestRecord(requestFile);
            throw new IllegalStateException("Could not prepare backup request", error);
        }
        activeName = name;
        String requestedName = name;
        Path durableRecord = requestFile;
        try {
            executor.execute(() -> execute(start, requestedName, durableRecord));
        } catch (RuntimeException error) {
            running.set(false);
            if (requestFile != null) try { Files.deleteIfExists(requestFile); } catch (IOException ignored) { }
            throw error;
        }
        return new Result("RUNNING", start, null, 0, 0, null, null, null);
    }

    @Override public void close() { executor.shutdownNow(); }

    private static String hashKey(String key) throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(digest) + ".request";
    }

    private String newName(Instant start) {
        return "baba-" + TIME.format(start) + "-" + UUID.randomUUID().toString().replace("-", "")
                + (crypto == null ? ".sql.gz" : BackupCrypto.SUFFIX);
    }

    private Result execute(Instant start, String requestedName, Path requestRecord) {
        return execute(start, requestedName, requestRecord, false);
    }

    private Result execute(Instant start, String requestedName, Path requestRecord, boolean onlyIfOverdue) {
        Path pending = null;
        long size = 0;
        String key = null;
        String stage = "lock";
        try (AutoCloseable acquired = lock.tryAcquire()) {
            if (acquired == null) {
                removeRequestRecord(requestRecord);
                return result("BUSY", start, 0, null, null, "Backup already running");
            }
            stage = "creation";
            Files.createDirectories(settings.directory());
            MysqlDump.privatePermissions(settings.directory());
            Path pendingDir = settings.directory().resolve("pending");
            Files.createDirectories(pendingDir);
            MysqlDump.privatePermissions(pendingDir);
            recoverPending();
            if (onlyIfOverdue) {
                if (hasPendingBackup()) return null;
                Instant last = lastSuccessfulBackup();
                if (last != null && !last.isBefore(Instant.now().minus(Duration.ofHours(26)))) return null;
            }
            latest = new Result("RUNNING", start, null, 0, 0, null, null, null);
            log.info("Backup started at {}", start);
            String name = requestedName == null ? newName(start) : requestedName;
            pending = pendingDir.resolve(name);
            BackupResult dumped = dumper.execute(pending);
            size = dumped.sizeBytes();
            stage = "upload";
            key = PREFIX + name;
            store.uploadAndVerify(key, pending, size, dumped.sha256());
            stage = "local finalization";
            Path completed = settings.directory().resolve(name);
            movePending(pending, completed);
            pending = null;
            stage = "retention";
            String warnings = rotate(completed, key);
            Result done = result("SUCCESS", start, size, completed.toString(), key, warnings);
            notifyFinished(BackupNotice.success(done));
            return done;
        } catch (Throwable error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            String status = pending != null && (stage.equals("upload") || stage.equals("local finalization")) ? "PARTIAL" : "FAILED";
            if (pending != null && status.equals("FAILED")) {
                try { Files.deleteIfExists(pending); } catch (Exception ignored) { }
            }
            if (status.equals("FAILED") && (stage.equals("lock") || stage.equals("creation")))
                removeRequestRecord(requestRecord);
            String safeError = stage + " failed (" + error.getClass().getSimpleName() + ")";
            log.error("Backup failed at stage {} status={} sizeBytes={}", stage, status, size, error);
            Result failed = result(status, start, size, status.equals("PARTIAL") ? pending.toString() : null, null, safeError);
            notifyFinished(BackupNotice.failure(failed, stage, error));
            if (error instanceof Error fatal) throw fatal;
            return failed;
        } finally { running.set(false); }
    }

    private void removeRequestRecord(Path record) {
        if (record == null) return;
        try { Files.deleteIfExists(record); }
        catch (IOException error) { log.warn("Could not clear unfinished backup request: {}", error.getClass().getSimpleName()); }
    }

    private static void movePending(Path source, Path target) throws IOException {
        try { Files.move(source, target, StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException unsupported) { Files.move(source, target); }
    }

    private void recoverPending() {
        Path pendingDir = settings.directory().resolve("pending");
        try {
            Files.createDirectories(pendingDir);
            MysqlDump.privatePermissions(pendingDir);
            List<Path> files;
            try (var stream = Files.list(pendingDir)) {
                files = stream.filter(p -> isBackupName(p.getFileName().toString()))
                        .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).sorted().toList();
            }
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    long size = Files.size(file);
                    if (size <= 0 || !validBackup(file)) {
                        log.warn("Pending backup failed integrity validation and needs manual review: {}", name);
                        continue;
                    }
                    String digest = checksum(file);
                    String key = PREFIX + name;
                    boolean recovered;
                    try { recovered = store.recover(key, file, size, digest); }
                    catch (RuntimeException mismatch) { recovered = false; }
                    if (!recovered) store.uploadAndVerify(key, file, size, digest);
                    movePending(file, settings.directory().resolve(name));
                    log.info("Recovered pending backup {}", name);
                } catch (Exception error) {
                    log.warn("Pending backup recovery failed for {}: {}", name, error.getClass().getSimpleName());
                }
            }
            cleanRequestRecords();
            inspectOrphans();
        } catch (Exception error) {
            log.warn("Backup recovery scan failed: {}", error.getClass().getSimpleName());
        }
    }

    private void cleanRequestRecords() {
        Path requests = settings.directory().resolve("requests");
        if (!Files.isDirectory(requests, LinkOption.NOFOLLOW_LINKS)) return;
        Instant cutoff = Instant.now().minus(REQUEST_RECORD_MAX_AGE);
        List<Path> records;
        try (var stream = Files.list(requests)) {
            records = stream.filter(p -> p.getFileName().toString().endsWith(".request")).toList();
        } catch (IOException error) {
            log.warn("Could not scan backup request records: {}", error.getClass().getSimpleName());
            return;
        }
        for (Path record : records) {
            try {
                if (Files.isRegularFile(record, LinkOption.NOFOLLOW_LINKS)
                        && Files.getLastModifiedTime(record).toInstant().isBefore(cutoff)) {
                    Files.delete(record);
                }
            } catch (IOException error) {
                log.warn("Could not remove old backup request record: {}", error.getClass().getSimpleName());
            }
        }
    }

    private boolean hasPendingBackup() {
        Path pendingDir = settings.directory().resolve("pending");
        try (var files = Files.list(pendingDir)) {
            return files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .filter(p -> isBackupName(p.getFileName().toString()))
                    .anyMatch(this::validBackup);
        } catch (IOException error) {
            log.warn("Could not inspect pending backups: {}", error.getClass().getSimpleName());
            return true; // Never create more dumps while pending state is unknown.
        }
    }

    private void inspectOrphans() {
        List<String> orphans = store.unverifiedKeys();
        inspectedOrphans.retainAll(orphans);
        for (String orphan : orphans) {
            if (!inspectedOrphans.add(orphan)) continue;
            try {
                var inspected = store.inspectOrphan(orphan);
                log.warn("Unverified cloud backup passed integrity inspection but needs manual review: {} sizeBytes={} sha256={}",
                        orphan, inspected.sizeBytes(), inspected.sha256());
            } catch (Exception error) {
                log.warn("Unverified cloud backup failed inspection and needs manual review: {} error={}",
                        orphan, error.getClass().getSimpleName());
            }
        }
    }

    private boolean validBackup(Path file) {
        try (var input = Files.newInputStream(file);
             var plain = file.getFileName().toString().endsWith(BackupCrypto.SUFFIX)
                     ? requireCrypto().decrypt(input) : input;
             var gzip = new java.util.zip.GZIPInputStream(plain)) {
            byte[] buffer = new byte[1024 * 1024];
            long bytes = 0;
            for (int n; (n = gzip.read(buffer)) != -1;) bytes += n;
            return bytes > 0;
        } catch (IOException error) { return false; }
    }

    private BackupCrypto requireCrypto() {
        if (crypto == null) throw new IllegalStateException("Encrypted backup key is unavailable");
        return crypto;
    }

    private static String checksum(Path file) throws Exception {
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(file)) {
            byte[] buffer = new byte[1024 * 1024];
            for (int n; (n = input.read(buffer)) != -1;) digest.update(buffer, 0, n);
        }
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    private String rotate(Path newest, String newestKey) {
        StringBuilder warnings = new StringBuilder();
        List<String> cloud = null;
        try {
            cloud = store.listKeys().stream()
                    .filter(k -> k.startsWith(PREFIX) && isBackupName(k.substring(PREFIX.length())))
                    .sorted(Comparator.reverseOrder()).toList();
            if (!cloud.contains(newestKey)) throw new IllegalStateException("New cloud backup missing");
        } catch (Exception error) {
            cloud = null;
            warnings.append("Cloud retention error; ");
            log.warn("Cloud backup retention failed: {}", error.getClass().getSimpleName());
        }
        try {
            List<Path> local;
            try (var files = Files.list(settings.directory())) {
                local = files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                        .filter(p -> isBackupName(p.getFileName().toString()))
                        .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed()).toList();
            }
            if (!local.contains(newest)) throw new IllegalStateException("New local backup missing");
            Set<Path> keepLocal = new HashSet<>();
            keepLocal.add(newest);
            local.stream().filter(p -> !p.equals(newest)).limit(settings.retention() - 1L).forEach(keepLocal::add);
            for (Path old : local) {
                if (keepLocal.contains(old)) continue;
                try { Files.delete(old); }
                catch (Exception error) { warnings.append("Local retention error; "); log.warn("Local backup retention failed: {}", error.getClass().getSimpleName()); }
            }
        } catch (Exception error) { warnings.append("Local retention error; "); log.warn("Local backup retention failed: {}", error.getClass().getSimpleName()); }
        if (cloud != null) {
            Set<String> keepCloud = new HashSet<>();
            keepCloud.add(newestKey);
            cloud.stream().filter(k -> !k.equals(newestKey)).limit(settings.retention() - 1L).forEach(keepCloud::add);
            for (String old : cloud) {
                if (keepCloud.contains(old)) continue;
                try { store.delete(old); }
                catch (Exception error) { warnings.append("Cloud retention error; "); log.warn("Cloud backup retention failed: {}", error.getClass().getSimpleName()); }
            }
        }
        return warnings.length() == 0 ? null : warnings.toString().trim();
    }

    private Result result(String status, Instant start, long size, String local, String key, String error) {
        Instant end = Instant.now();
        Result result = new Result(status, start, end, Duration.between(start, end).toMillis(), size, local, key, error);
        if (!status.equals("BUSY")) latest = result;
        log.info("Backup status={} started={} completed={} durationMs={} sizeBytes={}", status, start, end, result.durationMillis(), size);
        return result;
    }
}
