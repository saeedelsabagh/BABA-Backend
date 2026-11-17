package com.baba.backup;

import java.nio.file.Path;
import java.time.Duration;

public record BackupSettings(Path directory, Path mysqldump, String jdbcUrl, String username,
        String password, String endpoint, String accessKey, String secretKey, String bucket,
        String region, int retention, Duration timeout) {
    public BackupSettings {
        if (retention < 1) throw new IllegalArgumentException("Backup retention must be positive");
        if (timeout.isNegative() || timeout.isZero()) throw new IllegalArgumentException("Backup timeout must be positive");
        if (endpoint.isBlank() || accessKey.isBlank() || secretKey.isBlank() || bucket.isBlank())
            throw new IllegalArgumentException("R2 backup configuration is incomplete");
        if (!endpoint.startsWith("https://")) throw new IllegalArgumentException("R2 endpoint must use HTTPS");
        if (!jdbcUrl.startsWith("jdbc:mysql://")) throw new IllegalArgumentException("Backups require a MySQL JDBC URL");
        if (username.isBlank() || password.isBlank()) throw new IllegalArgumentException("Database backup credentials are missing");
        if (!java.nio.file.Files.isRegularFile(mysqldump)) throw new IllegalArgumentException("Configured mysqldump executable does not exist");
    }

    @Override public String toString() {
        return "BackupSettings[directory=" + directory + ", retention=" + retention + ", timeout=" + timeout + "]";
    }
}
