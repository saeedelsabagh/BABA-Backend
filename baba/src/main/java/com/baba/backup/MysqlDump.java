package com.baba.backup;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

final class MysqlDump implements DumpExecutor {

    private static final Logger LOGGER =
            Logger.getLogger(MysqlDump.class.getName());

    private static final long DEFAULT_MIN_FREE_SPACE = 500L * 1024 * 1024;

    private static final int MAX_ERROR_SIZE = 16 * 1024;

    private static final String DATABASE_PATH_REGEX =
            "/[A-Za-z0-9_$][A-Za-z0-9_$.-]*";

    private static final Set<String> SSL_MODES = Set.of(
            "DISABLED", "PREFERRED", "REQUIRED", "VERIFY_CA", "VERIFY_IDENTITY"
    );

    private static final ReentrantLock BACKUP_LOCK = new ReentrantLock();

    private final BackupSettings settings;
    private final long minFreeSpace;
    private final BackupCrypto crypto;

    MysqlDump(BackupSettings settings) {
        this(settings, DEFAULT_MIN_FREE_SPACE);
    }

    MysqlDump(BackupSettings settings, long minFreeSpaceBytes) {
        this(settings, minFreeSpaceBytes, null);
    }

    MysqlDump(BackupSettings settings, long minFreeSpaceBytes, BackupCrypto crypto) {

        if (settings == null) {
            throw new IllegalArgumentException("settings must not be null");
        }
        Duration timeout = settings.timeout();
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException(
                    "Backup timeout must be set and greater than zero"
            );
        }
        if (minFreeSpaceBytes < 0) {
            throw new IllegalArgumentException(
                    "minFreeSpaceBytes must not be negative"
            );
        }
        this.settings = settings;
        this.minFreeSpace = minFreeSpaceBytes;
        this.crypto = crypto;
    }

    @Override
    public BackupResult create(Path output) throws Exception {

        if (!BACKUP_LOCK.tryLock()) {
            throw new IOException("Another backup is already running");
        }

        try {
            return doCreate(output);
        } finally {
            BACKUP_LOCK.unlock();
        }
    }

    private BackupResult doCreate(Path output) throws Exception {

        long startedAt = System.nanoTime();

        if (output == null) {
            throw new IOException("Invalid backup output path");
        }
        output = output.toAbsolutePath();

        validateOutput(output);

        Path directory = output.getParent();

        URI uri = parseJdbcUrl(settings.jdbcUrl());

        Path mysqldump = settings.mysqldump();

        validateExecutable(mysqldump);

        checkDiskSpace(directory);

        cleanOldTempFiles(directory);

        String database = uri.getPath().substring(1);

        Path credentials = null;
        Path temporaryOutput = null;

        try {
            credentials = Files.createTempFile(
                    directory, ".mysql-", ".cnf"
            );

            requirePrivatePermissions(credentials);

            Files.writeString(credentials, buildOptionsFile(uri));

            final Path tempFile = Files.createTempFile(
                    directory, ".backup-", ".gz"
            );
            temporaryOutput = tempFile;

            List<String> command = new ArrayList<>(List.of(
                    mysqldump.toString(),
                    "--defaults-extra-file=" + credentials.toAbsolutePath(),
                    "--single-transaction",
                    "--quick",
                    "--routines",
                    "--triggers",
                    "--events",
                    "--hex-blob",
                    "--skip-extended-insert",
                    "--no-tablespaces",
                    "--default-character-set=utf8mb4",

                    "--",
                    database
            ));

            ProcessBuilder builder = new ProcessBuilder(command);

            builder.redirectErrorStream(false);

            keepOnlyNeededEnvironmentVariables(builder);

            Process process = builder.start();

            process.getOutputStream().close();

            AtomicLong sqlBytes = new AtomicLong();

            AtomicReference<Throwable> writerError =
                    new AtomicReference<>();

            ByteArrayOutputStream errorOutput =
                    new ByteArrayOutputStream();

            Thread writer = new Thread(() -> {
                try (InputStream input = process.getInputStream();
                     GZIPOutputStream gzip = new GZIPOutputStream(crypto == null
                             ? Files.newOutputStream(tempFile)
                             : crypto.encrypt(Files.newOutputStream(tempFile)))) {

                    byte[] buffer = new byte[65536];
                    int count;

                    while ((count = input.read(buffer)) != -1) {
                        gzip.write(buffer, 0, count);
                        sqlBytes.addAndGet(count);
                    }

                } catch (Throwable error) {
                    writerError.set(error);

                    process.destroyForcibly();
                }
            }, "mysql-backup-writer");

            Thread errorReader = new Thread(() -> {
                try (InputStream input = process.getErrorStream()) {

                    byte[] buffer = new byte[2048];
                    int count;

                    while ((count = input.read(buffer)) != -1) {

                        synchronized (errorOutput) {
                            int remaining =
                                    MAX_ERROR_SIZE - errorOutput.size();

                            if (remaining > 0) {
                                errorOutput.write(
                                        buffer, 0,
                                        Math.min(count, remaining)
                                );
                            }
                        }
                    }

                } catch (IOException error) {
                    LOGGER.warning("Could not read mysqldump error stream");
                }
            }, "mysql-backup-error-reader");

            writer.start();
            errorReader.start();

            boolean finished;

            try {
                finished = process.waitFor(
                        settings.timeout().toMillis(),
                        TimeUnit.MILLISECONDS
                );

            } catch (InterruptedException error) {

                stopProcess(process);

                closeProcessStreams(process);

                joinSafely(writer);
                joinSafely(errorReader);

                Thread.currentThread().interrupt();

                throw error;
            }

            if (!finished) {
                stopProcess(process);
            }

            writer.join();
            errorReader.join();

            if (!finished) {

                throw new IOException(
                        "mysqldump timed out: " + getSafeError(errorOutput)
                );
            }

            if (writerError.get() != null) {
                throw new IOException(
                        "Backup writing failed",
                        writerError.get()
                );
            }

            if (process.exitValue() != 0) {
                throw new IOException(
                        "mysqldump failed with exit code "
                                + process.exitValue()
                                + ": " + getSafeError(errorOutput)
                );
            }

            if (sqlBytes.get() == 0) {
                throw new IOException("mysqldump produced empty SQL");
            }

            validateGzip(temporaryOutput, sqlBytes.get());

            requirePrivatePermissions(temporaryOutput);

            fsync(temporaryOutput);

            moveAtomically(temporaryOutput, output);

            temporaryOutput = null;

            privatePermissions(output);

            String sha256 = calculateSha256(output);
            long size = Files.size(output);
            Duration duration = Duration.ofNanos(System.nanoTime() - startedAt);

            LOGGER.info("Backup finished: " + output
                    + " size=" + size + " bytes"
                    + " sha256=" + sha256
                    + " duration=" + duration.toSeconds() + "s");

            return new BackupResult(output, size, sha256, duration);

        } catch (InterruptedException error) {

            deleteQuietly(temporaryOutput);

            Thread.currentThread().interrupt();

            throw error;

        } catch (Exception error) {

            deleteQuietly(temporaryOutput);

            throw error;

        } finally {

            deleteQuietly(credentials);
        }
    }

    private static void validateOutput(Path output) throws IOException {

        if (output.getParent() == null) {
            throw new IOException("Invalid backup output path");
        }

        Files.createDirectories(output.getParent());
    }

    private static URI parseJdbcUrl(String jdbcUrl) throws IOException {

        if (jdbcUrl == null
                || !jdbcUrl.startsWith("jdbc:mysql://")) {
            throw new IOException("Invalid MySQL JDBC URL");
        }

        try {
            URI uri = URI.create(jdbcUrl.substring(5));

            String database = uri.getPath();

            if (uri.getHost() == null
                    || database == null
                    || !database.matches(DATABASE_PATH_REGEX)) {
                throw new IOException(
                        "Invalid MySQL database configuration"
                );
            }

            return uri;

        } catch (IllegalArgumentException error) {
            throw new IOException("Invalid MySQL JDBC URL", error);
        }
    }

    private static void validateExecutable(Path executable)
            throws IOException {

        if (executable == null
                || !Files.isRegularFile(executable)) {
            throw new IOException("mysqldump executable not found");
        }

        if (!Files.isExecutable(executable)) {
            throw new IOException("mysqldump is not executable");
        }
    }

    private void checkDiskSpace(Path directory) throws IOException {

        FileStore store = Files.getFileStore(directory);

        if (store.getUsableSpace() < minFreeSpace) {
            throw new IOException("Not enough disk space for backup");
        }
    }

    private String buildOptionsFile(URI uri) throws IOException {

        StringBuilder options = new StringBuilder("[client]\n");

        options.append(option("host", uri.getHost()));
        options.append(option("port", String.valueOf(
                uri.getPort() < 0 ? 3306 : uri.getPort()
        )));
        options.append(option("user", settings.username()));

        String password = settings.password();
        if (password != null && !password.isEmpty()) {
            options.append(option("password", password));
        }

        String sslMode = sslModeFrom(uri);
        if (sslMode != null) {
            options.append("loose-ssl-mode=").append(sslMode).append('\n');
        }

        options.append("[mysqldump]\n");
        options.append("loose-column-statistics=0\n");

        return options.toString();
    }

    private static String sslModeFrom(URI uri) throws IOException {

        String query = uri.getRawQuery();

        if (query == null) {
            return null;
        }

        String mode = null;
        boolean useSsl = false;

        for (String pair : query.split("&")) {

            int index = pair.indexOf('=');

            if (index < 0) {
                continue;
            }

            String key = pair.substring(0, index);
            String value = pair.substring(index + 1);

            if (key.equalsIgnoreCase("sslMode")) {
                mode = value.toUpperCase(Locale.ROOT);
            } else if (key.equalsIgnoreCase("useSSL")) {
                useSsl = Boolean.parseBoolean(value);
            }
        }

        if (mode != null) {
            if (!SSL_MODES.contains(mode)) {
                throw new IOException("Unsupported sslMode in JDBC URL");
            }
            return mode;
        }

        return useSsl ? "REQUIRED" : null;
    }

    private static String option(String name, String value)
            throws IOException {

        if (value == null
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0
                || value.indexOf('\0') >= 0) {
            throw new IOException("Invalid MySQL backup option");
        }

        return name + "=\""
                + value.replace("\\", "\\\\")
                       .replace("\"", "\\\"")
                + "\"\n";
    }

    private static void keepOnlyNeededEnvironmentVariables(
            ProcessBuilder builder) {

        Map<String, String> environment = builder.environment();

        String path = environment.get("PATH");
        String systemRoot = environment.get("SystemRoot");

        environment.clear();

        if (path != null) {
            environment.put("PATH", path);
        }

        if (systemRoot != null) {
            environment.put("SystemRoot", systemRoot);
        }
    }

    private void validateGzip(Path file, long expectedBytes)
            throws IOException {

        long actualBytes = 0;

        try (GZIPInputStream gzip =
                     new GZIPInputStream(crypto == null ? Files.newInputStream(file)
                             : crypto.decrypt(Files.newInputStream(file)))) {

            byte[] buffer = new byte[65536];
            int count;

            while ((count = gzip.read(buffer)) != -1) {
                actualBytes += count;
            }
        }

        if (actualBytes != expectedBytes) {
            throw new IOException("Compressed backup validation failed");
        }
    }

    private static void fsync(Path file) {

        try (FileChannel channel =
                     FileChannel.open(file, StandardOpenOption.WRITE)) {

            channel.force(true);

        } catch (IOException error) {
            LOGGER.warning("Could not fsync backup file: " + error.getMessage());
        }
    }

    private static void moveAtomically(Path source, Path target)
            throws IOException {

        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);

        } catch (AtomicMoveNotSupportedException error) {

            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String calculateSha256(Path file) throws Exception {

        MessageDigest digest = MessageDigest.getInstance("SHA-256");

        try (InputStream input = Files.newInputStream(file)) {

            byte[] buffer = new byte[65536];
            int count;

            while ((count = input.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
        }

        return HexFormat.of().formatHex(digest.digest());
    }

    private void cleanOldTempFiles(Path directory) {

        Instant cutoff = Instant.now().minus(settings.timeout().multipliedBy(2));

        for (String pattern : List.of(".mysql-*.cnf", ".backup-*.gz")) {

            try (DirectoryStream<Path> files =
                         Files.newDirectoryStream(directory, pattern)) {

                for (Path file : files) {

                    if (Files.isRegularFile(file)
                            && Files.getLastModifiedTime(file)
                                    .toInstant().isBefore(cutoff)) {

                        deleteQuietly(file);
                    }
                }

            } catch (IOException error) {
                LOGGER.warning("Could not clean old temp files: "
                        + error.getMessage());
            }
        }
    }

    static void requirePrivatePermissions(Path path) throws IOException {

        PosixFileAttributeView posix =
                Files.getFileAttributeView(
                        path, PosixFileAttributeView.class
                );

        if (posix != null) {

            Set<PosixFilePermission> permissions =
                    PosixFilePermissions.fromString(
                            Files.isDirectory(path)
                                    ? "rwx------"
                                    : "rw-------"
                    );

            posix.setPermissions(permissions);
            return;
        }

        AclFileAttributeView acl =
                Files.getFileAttributeView(
                        path, AclFileAttributeView.class
                );

        if (acl != null) {

            var owner = acl.getOwner();

            var entry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(
                            EnumSet.allOf(AclEntryPermission.class)
                    )
                    .build();

            acl.setAcl(List.of(entry));
            return;
        }

        throw new IOException(
                "Cannot restrict file permissions on this file system"
        );
    }

    static void privatePermissions(Path path) {

        try {
            requirePrivatePermissions(path);

        } catch (Exception error) {
            LOGGER.warning(
                    "Could not apply private file permissions: "
                            + error.getMessage()
            );
        }
    }

    private static String getSafeError(
            ByteArrayOutputStream errorOutput) {

        synchronized (errorOutput) {

            String message = errorOutput.toString(
                    StandardCharsets.UTF_8
            );

            return message.isBlank()
                    ? "No error details available"
                    : message;
        }
    }

    private static void stopProcess(Process process) {

        process.destroyForcibly();

        try {
            process.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private static void closeProcessStreams(Process process) {

        try {
            process.getInputStream().close();
            process.getErrorStream().close();
            process.getOutputStream().close();
        } catch (IOException error) {
            LOGGER.warning("Could not close process streams");
        }
    }

    private static void joinSafely(Thread thread) {

        boolean interrupted = false;

        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException error) {
                interrupted = true;
            }
        }

        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void deleteQuietly(Path path) {

        if (path == null) {
            return;
        }

        try {
            Files.deleteIfExists(path);
        } catch (IOException error) {
            LOGGER.warning(
                    "Could not delete temporary file: " + path
            );
        }
    }
}
