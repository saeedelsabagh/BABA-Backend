package com.baba.backup;

import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;

final class BackupWatchdog {
    private static final Duration REPEAT_EVERY = Duration.ofHours(24);
    private final BackupService service;
    private final BackupNotifier notifier;
    private final Duration staleAfter;
    private final Instant startedAt = Instant.now();
    private Instant lastAlert;

    BackupWatchdog(BackupService service, BackupNotifier notifier, Duration staleAfter) {
        if (staleAfter == null || staleAfter.compareTo(Duration.ofHours(1)) < 0) {
            throw new IllegalArgumentException("Backup stale-after-hours must be at least 1");
        }
        this.service = service;
        this.notifier = notifier;
        this.staleAfter = staleAfter;
    }

    @Scheduled(fixedDelayString = "${app.backup.watchdog-interval:PT1H}", initialDelayString = "PT15M")
    void check() { check(Instant.now()); }

    void check(Instant now) {
        Instant last = service.lastSuccessfulBackup();
        Instant reference = last != null ? last : startedAt;
        Duration age = Duration.between(reference, now);
        if (age.compareTo(staleAfter) <= 0) return;
        if (lastAlert != null && Duration.between(lastAlert, now).compareTo(REPEAT_EVERY) < 0) return;
        lastAlert = now;
        notifier.backupStale(last, age, staleAfter);
    }
}
