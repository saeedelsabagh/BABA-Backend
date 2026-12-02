package com.baba.backup;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

public record BackupResult(
        Path path,
        long sizeBytes,
        String sha256,
        Duration duration
) {

    public BackupResult {
        Objects.requireNonNull(path, "Backup path must not be null");
        Objects.requireNonNull(sha256, "SHA-256 must not be null");
        Objects.requireNonNull(duration, "Backup duration must not be null");

        if (sizeBytes <= 0) {
            throw new IllegalArgumentException(
                    "Backup size must be greater than zero"
            );
        }

        if (!sha256.matches("[a-fA-F0-9]{64}")) {
            throw new IllegalArgumentException("Invalid SHA-256 hash");
        }

        if (duration.isNegative()) {
            throw new IllegalArgumentException(
                    "Backup duration cannot be negative"
            );
        }

        sha256 = sha256.toLowerCase(Locale.ROOT);
        path = path.toAbsolutePath().normalize();
    }
}
