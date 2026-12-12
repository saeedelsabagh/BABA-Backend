package com.baba.backup;

import java.time.Duration;
import java.time.Instant;

interface BackupNotifier {
    BackupNotifier NONE = new BackupNotifier() { };

    default void backupFinished(BackupNotice notice) { }

    default void backupStale(Instant lastSuccess, Duration age, Duration threshold) { }
}
