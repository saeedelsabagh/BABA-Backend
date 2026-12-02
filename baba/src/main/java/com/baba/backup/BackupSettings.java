package com.baba.backup;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

public record BackupSettings(
        Path directory,
        Path mysqldump,
        String jdbcUrl,
        String username,
        String password,
        String endpoint,
        String accessKey,
        String secretKey,
        String bucket,
        String region,
        int retention,
        Duration timeout
) {

    private static final int MAX_RETENTION = 365;

    private static final Duration MAX_TIMEOUT = Duration.ofHours(24);

    private static final String DATABASE_PATH_REGEX =
            "/[A-Za-z0-9_$][A-Za-z0-9_$.-]*";

    private static final String BUCKET_REGEX =
            "[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]";

    public BackupSettings {

        Objects.requireNonNull(directory, "Backup directory is required");
        Objects.requireNonNull(mysqldump, "Mysqldump path is required");
        Objects.requireNonNull(timeout, "Backup timeout is required");

        directory = directory.toAbsolutePath().normalize();
        mysqldump = mysqldump.toAbsolutePath().normalize();

        if (Files.exists(directory) && !Files.isDirectory(directory)) {
            throw new IllegalArgumentException(
                    "Backup directory is not a directory"
            );
        }

        jdbcUrl = requireText(jdbcUrl, "Database URL is required");
        username = requireText(username, "Database username is required");
        requireNotBlank(password, "Database password is required");

        validateJdbcUrl(jdbcUrl);

        endpoint = requireText(endpoint, "Cloud endpoint is required");
        accessKey = requireText(accessKey, "Cloud access key is required");
        secretKey = requireText(secretKey, "Cloud secret key is required");
        bucket = requireText(bucket, "Cloud bucket is required");
        region = requireText(region, "Cloud region is required");

        validateEndpoint(endpoint);

        if (!bucket.matches(BUCKET_REGEX)) {
            throw new IllegalArgumentException(
                    "Invalid bucket name: use 3-63 lowercase letters, digits, '-' or '.'"
            );
        }

        if (retention < 1 || retention > MAX_RETENTION) {
            throw new IllegalArgumentException(
                    "Backup retention must be between 1 and " + MAX_RETENTION
            );
        }

        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException(
                    "Backup timeout must be positive"
            );
        }

        if (timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException(
                    "Backup timeout must not be longer than "
                            + MAX_TIMEOUT.toHours() + " hours"
            );
        }

        validateDumpFile(mysqldump);
    }

    private static String requireText(String value, String message) {
        requireNotBlank(value, message);
        return value.strip();
    }

    private static void requireNotBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void validateJdbcUrl(String jdbcUrl) {

        if (!jdbcUrl.startsWith("jdbc:mysql://")) {
            throw new IllegalArgumentException(
                    "Backups require a MySQL JDBC URL"
            );
        }

        URI uri;
        try {
            uri = URI.create(jdbcUrl.substring(5));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Invalid MySQL JDBC URL",
                    exception
            );
        }

        if (uri.getHost() == null) {
            throw new IllegalArgumentException(
                    "MySQL JDBC URL must contain a host"
            );
        }

        String path = uri.getPath();

        if (path == null || !path.matches(DATABASE_PATH_REGEX)) {
            throw new IllegalArgumentException(
                    "MySQL JDBC URL must contain a valid database name"
            );
        }
    }

    private static void validateEndpoint(String endpoint) {

        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Invalid cloud endpoint",
                    exception
            );
        }

        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null) {
            throw new IllegalArgumentException(
                    "Cloud endpoint must be a valid HTTPS URL"
            );
        }
    }

    private static void validateDumpFile(Path mysqldump) {

        if (!Files.isRegularFile(mysqldump)) {
            throw new IllegalArgumentException(
                    "Configured mysqldump file does not exist"
            );
        }

        if (!Files.isExecutable(mysqldump)) {
            throw new IllegalArgumentException(
                    "Configured mysqldump file is not executable"
            );
        }
    }

    @Override
    public String toString() {
        return "BackupSettings["
                + "directory=" + directory
                + ", retention=" + retention
                + ", timeout=" + timeout
                + "]";
    }
}
