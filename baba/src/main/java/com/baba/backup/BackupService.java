package com.baba.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class BackupService implements AutoCloseable {
    static final String PREFIX = "backups/full/";
    private static final Pattern NAME = Pattern.compile("baba-\\d{8}T\\d{6}Z-[0-9a-f]{32}\\.sql\\.gz");
    static boolean isBackupName(String name) { return NAME.matcher(name).matches(); }
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final Duration PENDING_MAX_AGE = Duration.ofDays(3);
    private static final Duration ORPHAN_MIN_AGE = Duration.ofDays(2);
    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    private final BackupSettings settings;
    private final DumpExecutor dumper;
    private final BackupStore store;
    private final BackupLock lock;
    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "backup-runner");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Result latest;

    BackupService(BackupSettings settings, DumpExecutor dumper, BackupStore store, BackupLock lock) {
        this.settings = settings; this.dumper = dumper; this.store = store; this.lock = lock;
    }

    public record Result(String status, Instant startedAt, Instant completedAt, long durationMillis,
                         long sizeBytes, String localFile, String cloudKey, String error) {}

    public Result latest() { return latest; }

    public Result run() {
        Instant start = Instant.now();
        if (!running.compareAndSet(false, true)) return result("BUSY", start, 0, null, null, "Backup already running");
        return execute(start);
    }

    public Result start() {
        Instant start = Instant.now();
        if (!running.compareAndSet(false, true)) return result("BUSY", start, 0, null, null, "Backup already running");
        try {
            executor.execute(() -> execute(start));
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
        return new Result("RUNNING", start, null, 0, 0, null, null, null);
    }

    @Override public void close() { executor.shutdownNow(); }

    private Result execute(Instant start) {
        Path pending = null;
        long size = 0;
        String key = null;
        String stage = "lock";
        try (AutoCloseable acquired = lock.tryAcquire()) {
            if (acquired == null) return result("BUSY", start, 0, null, null, "Backup already running");
            latest = new Result("RUNNING", start, null, 0, 0, null, null, null);
            log.info("Backup started at {}", start);
            stage = "creation";
            Files.createDirectories(settings.directory());
            MysqlDump.privatePermissions(settings.directory());
            Path pendingDir = settings.directory().resolve("pending");
            Files.createDirectories(pendingDir);
            MysqlDump.privatePermissions(pendingDir);
            cleanStalePending(pendingDir);
            String name = "baba-" + TIME.format(start) + "-" + UUID.randomUUID().toString().replace("-", "") + ".sql.gz";
            pending = pendingDir.resolve(name);
            BackupResult dumped = dumper.execute(pending);
            size = dumped.sizeBytes();
            stage = "upload";
            key = PREFIX + name;
            store.uploadAndVerify(key, pending, size, dumped.sha256());
            stage = "local finalization";
            Path completed = settings.directory().resolve(name);
            try { Files.move(pending, completed, StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException unsupported) { Files.move(pending, completed); }
            pending = null;
            stage = "retention";
            String warnings = rotate(completed, key);
            return result("SUCCESS", start, size, completed.toString(), key, warnings);
        } catch (Throwable error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            String status = pending != null && (stage.equals("upload") || stage.equals("local finalization")) ? "PARTIAL" : "FAILED";
            if (pending != null && status.equals("FAILED")) {
                try { Files.deleteIfExists(pending); } catch (Exception ignored) { }
            }
            String safeError = stage + " failed (" + error.getClass().getSimpleName() + ")";
            log.error("Backup failed at stage {} status={} sizeBytes={}", stage, status, size, error);
            Result failed = result(status, start, size, status.equals("PARTIAL") ? pending.toString() : null, null, safeError);
            if (error instanceof Error fatal) throw fatal;
            return failed;
        } finally { running.set(false); }
    }

    private void cleanStalePending(Path pendingDir) {
        Instant cutoff = Instant.now().minus(PENDING_MAX_AGE);
        List<Path> files;
        try (var stream = Files.list(pendingDir)) {
            files = stream.toList();
        } catch (IOException error) {
            log.warn("Could not scan the pending directory: {}", error.getClass().getSimpleName());
            return;
        }
        for (Path file : files) {
            String fileName = file.getFileName().toString();
            try {
                if (isBackupName(fileName)
                        && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        && Files.getLastModifiedTime(file).toInstant().isBefore(cutoff)) {
                    Files.delete(file);
                    log.warn("Removed stale pending backup {}", fileName);
                }
            } catch (IOException error) {
                log.warn("Could not remove stale pending backup: {}", error.getClass().getSimpleName());
            }
        }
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
            try {
                int removed = store.deleteOrphans(ORPHAN_MIN_AGE);
                if (removed > 0) log.warn("Removed {} unverified cloud backup objects", removed);
            } catch (Exception error) {
                warnings.append("Cloud orphan cleanup error; ");
                log.warn("Cloud orphan cleanup failed: {}", error.getClass().getSimpleName());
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
