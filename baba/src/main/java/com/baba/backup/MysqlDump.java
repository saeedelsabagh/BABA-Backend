package com.baba.backup;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

interface DumpExecutor { void create(Path output) throws Exception; }

final class MysqlDump implements DumpExecutor {
    private final BackupSettings settings;
    MysqlDump(BackupSettings settings) { this.settings = settings; }

    @Override public void create(Path output) throws Exception {
        URI uri = URI.create(settings.jdbcUrl().substring(5));
        String database = uri.getPath() == null ? "" : uri.getPath().replaceFirst("^/", "");
        if (uri.getHost() == null || !database.matches("[A-Za-z0-9_-]+"))
            throw new IOException("Invalid MySQL backup connection settings");
        Path credentials = Files.createTempFile(output.getParent(), ".mysql-", ".cnf");
        privatePermissions(credentials);
        try {
            String options = "[client]\n" + option("host", uri.getHost())
                    + option("port", String.valueOf(uri.getPort() < 0 ? 3306 : uri.getPort()))
                    + option("user", settings.username()) + option("password", settings.password());
            Files.writeString(credentials, options);
            List<String> command = new ArrayList<>(List.of(settings.mysqldump().toString(),
                    "--defaults-extra-file=" + credentials.toAbsolutePath(), "--single-transaction",
                    "--quick", "--routines", "--triggers", "--events", "--hex-blob",
                    "--no-tablespaces", "--default-character-set=utf8mb4", database));
            ProcessBuilder builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
            for (String secret : List.of("MYSQL_PWD", "R2_SECRET_ACCESS_KEY", "R2_ACCESS_KEY_ID",
                    "BABA_DB_PASSWORD", "DB_PASSWORD", "JWT_SECRET")) builder.environment().remove(secret);
            Process process = builder.start();
            AtomicLong sqlBytes = new AtomicLong();
            AtomicReference<Throwable> writerError = new AtomicReference<>();
            Thread writer = Thread.ofVirtual().start(() -> {
                try (InputStream input = process.getInputStream();
                     GZIPOutputStream gzip = new GZIPOutputStream(Files.newOutputStream(output))) {
                    byte[] buffer = new byte[65536];
                    int count;
                    while ((count = input.read(buffer)) != -1) { gzip.write(buffer, 0, count); sqlBytes.addAndGet(count); }
                } catch (Throwable error) { writerError.set(error); }
            });
            boolean finished;
            try { finished = process.waitFor(settings.timeout().toMillis(), TimeUnit.MILLISECONDS); }
            catch (InterruptedException error) { process.destroyForcibly(); Thread.currentThread().interrupt(); throw error; }
            if (!finished) process.destroyForcibly();
            writer.join();
            if (!finished) throw new IOException("mysqldump timed out");
            if (process.exitValue() != 0) throw new IOException("mysqldump failed with exit code " + process.exitValue());
            if (writerError.get() != null) throw new IOException("Backup compression failed", writerError.get());
            if (sqlBytes.get() == 0) throw new IOException("mysqldump produced empty SQL");
            long validatedBytes = 0;
            try (GZIPInputStream gzip = new GZIPInputStream(Files.newInputStream(output))) {
                byte[] buffer = new byte[65536];
                int count;
                while ((count = gzip.read(buffer)) != -1) validatedBytes += count;
            }
            if (validatedBytes != sqlBytes.get() || Files.size(output) == 0)
                throw new IOException("Compressed backup validation failed");
            privatePermissions(output);
        } finally { Files.deleteIfExists(credentials); }
    }

    static void privatePermissions(Path path) throws IOException {
        var posix = Files.getFileAttributeView(path, java.nio.file.attribute.PosixFileAttributeView.class);
        if (posix != null) {
            Set<PosixFilePermission> permissions = PosixFilePermissions.fromString(Files.isDirectory(path) ? "rwx------" : "rw-------");
            posix.setPermissions(permissions);
        } else {
            AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
            if (acl != null) {
                var owner = acl.getOwner();
                var entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                        .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
                acl.setAcl(List.of(entry));
            }
        }
    }

    private static String option(String name, String value) throws IOException {
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\0') >= 0)
            throw new IOException("Invalid MySQL backup option");
        return name + "=\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"\n";
    }
}
